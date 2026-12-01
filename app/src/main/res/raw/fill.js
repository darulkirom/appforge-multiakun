/* Menempel teks tugas ke kotak chat yang sedang tampil. Tidak pernah menekan tombol kirim. */
function (text, path) {
  if (window.__multiakunStale || document.readyState === "loading") return "wait";
  if (location.origin !== "https://claude.ai" || location.pathname !== path) return "wait";
  var box = document.querySelector('[data-testid="chat-input"][contenteditable="true"]') ||
    document.querySelector('div.ProseMirror[contenteditable="true"]');
  if (!box || box.getClientRects().length === 0) return "wait";
  if (box.innerText.trim() !== "") return "occupied";
  box.focus();
  document.execCommand("insertText", false, text);
  return box.innerText.trim() !== "" ? "filled" : "failed";
}
