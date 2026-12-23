module.exports = async function respond(res, task) {
  res.setHeader("Access-Control-Allow-Origin", "*");
  res.setHeader("Access-Control-Allow-Methods", "GET, OPTIONS");
  res.setHeader("Access-Control-Allow-Headers", "Content-Type");
  if (res.req.method === "OPTIONS") return res.status(204).end();
  if (res.req.method !== "GET") return res.status(405).json({ ok: false, error: "Metode tidak diizinkan." });
  try {
    const data = await task();
    return res.status(200).json({ ok: true, ...data });
  } catch (error) {
    const detail = String(error?.message || error);
    const network = /ENOTFOUND|EAI_AGAIN|ECONN|fetch failed|timeout/i.test(detail);
    console.error("Xstream API:", detail);
    return res.status(network ? 503 : 502).json({
      ok: false, error: network ? "Gangguan jaringan ke Bstation." : "Bstation menolak atau gagal memproses permintaan.",
      detail
    });
  }
};