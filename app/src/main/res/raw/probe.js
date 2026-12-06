(async () => {
  if (location.origin !== 'https://claude.ai' || !window.multiakunBridge) return;
  // Pesan limit di halaman, mis. "Anda kehabisan pesan gratis sampai 18.00".
  const LIMIT = /^(anda (telah |sudah )?kehabisan pesan|you(['’]re| are) out of (free |extra )?(messages|usage)|you(['’]ve| have) (hit|reached) your [a-z0-9 -]{0,30}limit)/i;
  const TIME = /(?:sampai|hingga|until|resets?(?: at)?)\s*(?:pukul\s*)?(\d{1,2})(?:[.:](\d{2}))?\s*([ap]\.?m\.?)?(?![\d\/])/i;
  // Isi chat, ketikan, dan daftar riwayat diabaikan agar tidak salah deteksi. Subpohon yang cocok
  // dilewati seluruhnya saat pemindaian, jadi chat panjang tidak ikut dibaca.
  const SKIP = '[data-testid="user-message"], .font-claude-message, .font-claude-response, [data-is-streaming], [contenteditable="true"], textarea, pre, code, nav';

  const resetTime = (text) => {
    const m = text.match(TIME);
    if (!m) return 0;
    let hour = Number(m[1]);
    const minute = Number(m[2] || 0);
    const half = (m[3] || '').toLowerCase().charAt(0);
    if (half) hour = (hour % 12) + (half === 'p' ? 12 : 0);
    if (hour > 23 || minute > 59) return 0;
    const date = new Date();
    date.setHours(hour, minute, 0, 0);
    // Jam yang sudah lewat dianggap besok hanya jika jaraknya masuk akal (maks. 12 jam).
    const tomorrow = date.getTime() + 86400000;
    return date.getTime() < Date.now() && tomorrow - Date.now() <= 43200000 ? tomorrow : date.getTime();
  };
  const clean = (text) => text.replace(/\s+/g, ' ').trim();
  // Memindai simpul teks (murah) alih-alih membaca textContent setiap elemen, yang untuk
  // wadah besar berbiaya sebesar seluruh isinya.
  const findBanner = () => {
    const root = document.body || document.documentElement;
    if (!root) return null;
    const walker = document.createTreeWalker(root, NodeFilter.SHOW_ELEMENT | NodeFilter.SHOW_TEXT, {
      acceptNode: (node) => {
        if (node.nodeType === Node.TEXT_NODE) return NodeFilter.FILTER_ACCEPT;
        return node.matches(SKIP) ? NodeFilter.FILTER_REJECT : NodeFilter.FILTER_SKIP;
      },
    });
    for (let node = walker.nextNode(); node; node = walker.nextNode()) {
      const own = node.nodeValue;
      if (!own || own.length < 12 || own.length > 200) continue;
      let text = clean(own);
      if (!LIMIT.test(text)) continue;
      // Jam reset bisa berada di elemen tetangga; naik paling banyak tiga tingkat.
      let el = node.parentElement;
      for (let i = 0; i < 3 && el; i++, el = el.parentElement) {
        const full = clean(el.textContent || '');
        if (full.length > 200) break;
        text = full;
        if (TIME.test(full)) break;
      }
      return { resetAt: resetTime(text) };
    }
    return null;
  };
  const send = (data) => window.multiakunBridge.postMessage(JSON.stringify(data));

  // Pantau pesan limit yang muncul saat sedang chat, tanpa permintaan jaringan.
  if (!window.multiakunWatch) {
    let pending = false;
    let last = '';
    window.multiakunWatch = new MutationObserver(() => {
      if (pending) return;
      pending = true;
      setTimeout(() => {
        pending = false;
        // Halaman yang tidak terlihat tidak dipindai; pemeriksaan penuh terjadi saat diperbarui.
        if (document.hidden) return;
        const banner = findBanner();
        const key = banner ? String(banner.resetAt) : '';
        if (banner && key !== last) send({ banner });
        last = key;
      }, 1500);
    });
    window.multiakunWatch.observe(document.documentElement, { childList: true, subtree: true, characterData: true });
  }

  const out = { loggedOut: false, usage: null, avatar: null, banner: null, ready: false };
  const get = async (path) => {
    const res = await fetch(path, { credentials: 'include', headers: { accept: 'application/json' } });
    if (res.status === 401 || res.status === 403) out.loggedOut = true;
    if (!res.ok) throw new Error(String(res.status));
    return res.json();
  };
  try {
    const match = document.cookie.match(/(?:^|; )lastActiveOrg=([^;]+)/);
    let org = match && decodeURIComponent(match[1]);
    if (!org) {
      const list = await get('/api/organizations');
      const chosen = list.find((o) => (o.capabilities || []).includes('chat')) || list[0];
      org = chosen && chosen.uuid;
    }
    if (org) out.usage = await get('/api/organizations/' + encodeURIComponent(org) + '/usage');
  } catch (e) {}

  const findPhoto = (node, depth) => {
    if (!node || typeof node !== 'object' || depth > 3) return null;
    for (const [key, value] of Object.entries(node)) {
      if (typeof value === 'string' && /avatar|picture|photo/i.test(key) && /^(https:\/\/|\/)/.test(value)) {
        return value;
      }
      const nested = findPhoto(value, depth + 1);
      if (nested) return nested;
    }
    return null;
  };
  let fromApi = null;
  try { fromApi = findPhoto(await get('/api/account'), 0); } catch (e) {}
  const button = document.querySelector('[data-testid="user-menu-button"]');
  const img = button && button.querySelector('img');
  const photo = (img && img.src) || fromApi;
  // null = tidak diketahui, "" = dipastikan tanpa foto
  if (photo) out.avatar = new URL(photo, location.origin).href;
  else if (button) out.avatar = '';
  out.banner = findBanner();
  out.ready = !!document.querySelector('[data-testid="chat-input"], div[contenteditable="true"]');
  send(out);
})();
