(async () => {
  if (location.origin !== 'https://claude.ai' || !window.multiakunBridge) return;
  const out = { loggedOut: false, usage: null, avatar: null };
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
  window.multiakunBridge.postMessage(JSON.stringify(out));
})();
