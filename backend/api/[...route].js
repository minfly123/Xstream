/**
 * Xstream serverless Bstation API
 * App developer: PiiZx
 * Runs as Vercel Node.js Functions (no always-on server required).
 */
const WEB = "https://www.bilibili.tv/id";
const API = "https://api.bilibili.tv";
const UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/131.0.0.0 Safari/537.36";

let cookieCache = "";
let cookieExpires = 0;

async function getCookie() {
  if (cookieCache && Date.now() < cookieExpires) return cookieCache;
  const response = await fetch(WEB, {
    headers: { "User-Agent": UA },
    signal: AbortSignal.timeout(12000)
  });
  if (!response.ok) throw new Error(`Bstation homepage HTTP ${response.status}`);
  const cookies = response.headers.getSetCookie
    ? response.headers.getSetCookie()
    : [response.headers.get("set-cookie")].filter(Boolean);
  cookieCache = cookies.map(value => value.split(";")[0]).join("; ");
  cookieExpires = Date.now() + 5 * 60 * 1000;
  return cookieCache;
}

async function apiGet(endpoint, params = {}) {
  let lastError;
  for (let attempt = 0; attempt < 2; attempt++) {
    try {
      const cookie = await getCookie();
      const query = new URLSearchParams({ s_locale: "id_ID", platform: "web", device: "wap", build: "1", ...params });
      const response = await fetch(`${API}${endpoint}?${query}`, {
        headers: {
          "User-Agent": UA,
          Referer: "https://www.bilibili.tv/",
          Origin: "https://www.bilibili.tv",
          ...(cookie ? { Cookie: cookie } : {})
        },
        signal: AbortSignal.timeout(15000)
      });
      if (!response.ok) throw new Error(`Bstation HTTP ${response.status}`);
      const json = await response.json();
      if (json.code !== 0) throw new Error(`Bstation API ${json.code}: ${json.message || "unknown error"}`);
      return json.data;
    } catch (error) {
      lastError = error;
      if (attempt === 0) await new Promise(resolve => setTimeout(resolve, 500));
    }
  }
  throw lastError;
}

async function home(page = 1, size = 20) {
  const data = await apiGet("/intl/gateway/web/v2/home/recommend", { pn: String(page), ps: String(size) });
  const cards = (data?.cards || []).map(card => {
    const isOgv = Boolean(card.season_id);
    const id = isOgv ? card.season_id : (card.aid || card.id);
    if (!id) return null;
    return {
      type: isOgv ? "ogv" : "ugc", card_type: card.card_type,
      media_type: isOgv ? "ogv" : "ugc", id,
      title: card.title || "", cover: card.cover || "", duration: card.duration || null,
      view: card.view || null, author: card.author?.nickname || card.up_name || ""
    };
  }).filter(card => card && card.title); 
  return { cards };
}

async function search(keyword, page = 1, size = 20) {
  if (!keyword.trim()) throw new Error("Keyword wajib diisi");
  const data = await apiGet("/intl/gateway/web/v2/search_v2", { keyword, pn: String(page), ps: String(size) });
  const items = [];
  for (const mod of data?.modules || []) for (const item of mod.items || []) {
    const isOgv = Boolean(item.season_id);
    const id = isOgv ? item.season_id : (item.aid || item.id);
    if (!id || !item.title) continue;
    items.push({
      type: isOgv ? "ogv" : "ugc", id,
      title: item.title || "", cover: item.cover || "", duration: item.duration || null,
      view: item.view || null, author: item.author?.nickname || item.up_name || ""
    });
  }
  return { keyword, count: items.length, items };
}

async function episodes(seasonId) {
  const id = String(seasonId).match(/\d+/)?.[0];
  if (!id) throw new Error("Season ID tidak valid");
  const [series, data] = await Promise.all([
    apiGet("/intl/gateway/web/v2/ogv/play/series", { season_id: id }).catch(() => null),
    apiGet("/intl/gateway/web/v2/ogv/play/episodes", { season_id: id })
  ]);
  const list = [];
  for (const section of data?.sections || []) for (const ep of section.episodes || []) {
    list.push({ episode_id: ep.episode_id, title: ep.title_display || ep.short_title_display || "", cover: ep.cover || "", limit: ep.limit ?? null });
  }
  return { season_id: id, series: series?.series || [], count: list.length, episodes: list };
}

async function playurl(id, isOgv, quality) {
  const cleanId = String(id).match(/\d+/)?.[0];
  if (!cleanId) throw new Error("ID video/episode tidak valid");
  const params = isOgv
    ? { ep_id: cleanId, qn: String(quality), type: "0", tf: "0" }
    : { aid: cleanId, qn: String(quality), type: "0", tf: "0" };
  const data = await apiGet("/intl/gateway/web/playurl", params);
  const player = data?.playurl || data || {};
  const videoEntries = Array.isArray(player.video) ? player.video : [];
  const audioEntries = Array.isArray(player.audio_resource) ? player.audio_resource : [];
  const videos = videoEntries.map(entry => {
    const resource = entry.video_resource || entry;
    const stream = entry.stream_info || {};
    const url = resource.url || stream.url || entry.url || null;
    const backups = resource.backup_url || stream.backup_url || entry.backup_url || [];
    return {
      quality: resource.quality || entry.quality || stream.quality || null,
      bandwidth: resource.bandwidth || entry.bandwidth || stream.bandwidth || null,
      size: resource.size || entry.size || null,
      url,
      backup_url: Array.isArray(backups) ? backups : (backups ? [backups] : [])
    };
  }).filter(entry => typeof entry.url === "string" && entry.url.startsWith("http"));
  const audios = audioEntries.map(entry => {
    const resource = entry.audio_resource || entry;
    const url = resource.url || entry.url || null;
    const backups = resource.backup_url || entry.backup_url || [];
    return {
      quality: resource.quality || entry.quality || null,
      bandwidth: resource.bandwidth || entry.bandwidth || null,
      size: resource.size || entry.size || null,
      url,
      backup_url: Array.isArray(backups) ? backups : (backups ? [backups] : [])
    };
  }).filter(entry => typeof entry.url === "string" && entry.url.startsWith("http"));
  if (!videos.length) {
    const code = data?.code ?? player?.code ?? "NO_STREAM";
    const message = data?.message || player?.message || "Penyedia tidak mengirim format video yang dapat diputar.";
    throw new Error(`Bstation playurl ${code}: ${message}`);
  }
  return { quality: player.quality, duration_ms: player.duration, videos, audios };
}

async function subtitles(id, isOgv) {
  const cleanId = String(id).match(/\d+/)?.[0];
  if (!cleanId) throw new Error("ID video/episode tidak valid");
  const data = await apiGet("/intl/gateway/web/v2/subtitle",
    isOgv ? { episode_id: cleanId } : { aid: cleanId });
  return { subtitles: data?.subtitles || [] };
}

module.exports = async function handler(req, res) {
  res.setHeader("Access-Control-Allow-Origin", "*");
  res.setHeader("Access-Control-Allow-Methods", "GET, OPTIONS");
  res.setHeader("Access-Control-Allow-Headers", "Content-Type");
  res.setHeader("Cache-Control", "no-store");
  if (req.method === "OPTIONS") return res.status(204).end();
  if (req.method !== "GET") return res.status(405).json({ ok: false, error: "Method not allowed" });

  const url = new URL(req.url, "https://xstream-api.vercel.app");
  const route = url.pathname.replace(/\/+$/, "") || "/";
  try {
    if (route === "/health") return res.status(200).json({ ok: true, service: "Xstream API", developer: "PiiZx" });
    if (route === "/api/home") {
      const result = await home(Number(url.searchParams.get("page") || 1), Math.min(30, Number(url.searchParams.get("size") || 20)));
      return res.status(200).json({ ok: true, ...result });
    }
    if (route === "/api/search") {
      const result = await search(url.searchParams.get("q") || "", Number(url.searchParams.get("page") || 1), Math.min(30, Number(url.searchParams.get("size") || 20)));
      return res.status(200).json({ ok: true, ...result });
    }
    if (route === "/api/episodes") {
      const result = await episodes(url.searchParams.get("id") || "");
      return res.status(200).json({ ok: true, ...result });
    }
    if (route === "/api/playurl") {
      const result = await playurl(url.searchParams.get("id") || "", url.searchParams.get("type") === "ogv", Number(url.searchParams.get("quality") || 64));
      return res.status(200).json({ ok: true, ...result });
    }
    if (route === "/api/subtitles") {
      const result = await subtitles(url.searchParams.get("id") || "", url.searchParams.get("type") !== "ugc");
      return res.status(200).json({ ok: true, ...result });
    }
    return res.status(404).json({ ok: false, error: "Route not found" });
  } catch (error) {
    const raw = String(error?.message || error);
    const restricted = /10015001|版权地区受限|region restricted/i.test(raw);
    const network = /ENOTFOUND|EAI_AGAIN|ECONN|fetch failed|timeout/i.test(raw);
    const status = restricted ? 403 : network ? 503 : 502;
    const detail = restricted
      ? "Konten ini tidak tersedia untuk wilayah akun atau lokasi saat ini. Coba judul lain yang tersedia."
      : raw;
    return res.status(status).json({
      ok: false,
      error: restricted ? "Konten dibatasi wilayah" : network ? "Gangguan jaringan ke Bstation" : "Bstation gagal memproses permintaan",
      detail
    });
  }
};
