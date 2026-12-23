/**
 * Xstream catalogue bridge
 * Developer: PiiZx
 * Runtime: Node.js 20+
 *
 * Exposes Bstation catalogue metadata to the Android client.
 * Playback URL extraction and downloading are intentionally not exposed here.
 */
const http = require("node:http");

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
  if (!response.ok) throw new Error(`Bstation homepage returned HTTP ${response.status}`);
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
      const query = new URLSearchParams({ s_locale: "id_ID", platform: "web", ...params });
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
      if (attempt === 0) await new Promise(resolve => setTimeout(resolve, 700));
    }
  }
  throw lastError;
}

async function home(page = 1, size = 20) {
  const data = await apiGet("/intl/gateway/web/v2/home/recommend", {
    pn: String(page), ps: String(size)
  });
  return {
    cards: (data?.cards || []).map(card => ({
      type: card.type,
      card_type: card.card_type,
      id: card.season_id || card.aid || null,
      title: card.title || "",
      cover: card.cover || "",
      duration: card.duration || null,
      view: card.view || null,
      author: card.author?.nickname || null
    }))
  };
}

async function search(keyword, page = 1, size = 20) {
  if (!keyword.trim()) throw new Error("Search query is required");
  const data = await apiGet("/intl/gateway/web/v2/search_v2", {
    keyword, pn: String(page), ps: String(size)
  });
  const items = [];
  for (const module of data?.modules || []) {
    for (const item of module.items || []) {
      items.push({
        type: item.season_id ? "ogv" : "ugc",
        id: item.season_id || item.aid || item.id || null,
        title: item.title || "",
        cover: item.cover || "",
        duration: item.duration || null,
        view: item.view || null,
        author: item.author?.nickname || null
      });
    }
  }
  return { keyword, count: items.length, items };
}

async function episodes(seasonId) {
  const id = String(seasonId).match(/\d+/)?.[0];
  if (!id) throw new Error("A valid season ID is required");
  const [series, data] = await Promise.all([
    apiGet("/intl/gateway/web/v2/ogv/play/series", { season_id: id }).catch(() => null),
    apiGet("/intl/gateway/web/v2/ogv/play/episodes", { season_id: id })
  ]);
  const list = [];
  for (const section of data?.sections || []) {
    for (const episode of section.episodes || []) {
      list.push({
        episode_id: episode.episode_id,
        title: episode.title_display || episode.short_title_display || "",
        cover: episode.cover || "",
        limit: episode.limit ?? null
      });
    }
  }
  return { season_id: id, series: series?.series || [], count: list.length, episodes: list };
}


async function playurl(id, isOgv = false, quality = 64) {
  const cleanId = String(id).match(/\\d+/)?.[0];
  if (!cleanId) throw new Error("A valid media ID is required");
  const params = isOgv
    ? { ep_id: cleanId, qn: String(quality), type: "0", tf: "0" }
    : { aid: cleanId, qn: String(quality), type: "0", tf: "0" };
  const data = await apiGet("/intl/gateway/web/playurl", params);
  const player = data?.playurl || {};
  return {
    quality: player.quality,
    duration_ms: player.duration,
    videos: (player.video || []).map(entry => ({
      quality: entry.video_resource?.quality,
      bandwidth: entry.video_resource?.bandwidth,
      size: entry.video_resource?.size,
      url: entry.video_resource?.url || null,
      backup_url: entry.video_resource?.backup_url || null
    })).filter(entry => entry.url),
    audios: (player.audio_resource || []).map(entry => ({
      quality: entry.quality,
      bandwidth: entry.bandwidth,
      size: entry.size,
      url: entry.url || null,
      backup_url: entry.backup_url || []
    })).filter(entry => entry.url)
  };
}

async function subtitle(id, isOgv = true) {
  const cleanId = String(id).match(/\\d+/)?.[0];
  if (!cleanId) throw new Error("A valid media ID is required");
  const data = await apiGet("/intl/gateway/web/v2/subtitle",
    isOgv ? { episode_id: cleanId } : { aid: cleanId });
  return { subtitles: data?.subtitles || [] };
}

function send(response, status, body) {
  response.writeHead(status, {
    "Content-Type": "application/json; charset=utf-8",
    "Access-Control-Allow-Origin": "*",
    "Access-Control-Allow-Methods": "GET, OPTIONS",
    "Access-Control-Allow-Headers": "Content-Type"
  });
  response.end(JSON.stringify(body));
}

const server = http.createServer(async (request, response) => {
  if (request.method === "OPTIONS") return send(response, 204, {});
  if (request.method !== "GET") return send(response, 405, { ok: false, error: "Method not allowed" });
  const url = new URL(request.url, "http://localhost");
  try {
    if (url.pathname === "/health") return send(response, 200, { ok: true, service: "Xstream catalogue bridge" });
    if (url.pathname === "/api/home") {
      const result = await home(Number(url.searchParams.get("page") || 1), Number(url.searchParams.get("size") || 20));
      return send(response, 200, { ok: true, ...result });
    }
    if (url.pathname === "/api/search") {
      const result = await search(url.searchParams.get("q") || "", Number(url.searchParams.get("page") || 1), Number(url.searchParams.get("size") || 20));
      return send(response, 200, { ok: true, ...result });
    }
    if (url.pathname === "/api/episodes") {
      const result = await episodes(url.searchParams.get("id") || "");
      return send(response, 200, { ok: true, ...result });
    }
    return send(response, 404, { ok: false, error: "Route not found" });
  } catch (error) {
    const message = String(error?.message || error);
    const isNetwork = /ENOTFOUND|EAI_AGAIN|ECONN|fetch failed|timeout/i.test(message);
    return send(response, isNetwork ? 503 : 502, {
      ok: false,
      error: isNetwork ? "Upstream network/DNS error" : "Upstream API error",
      detail: message
    });
  }
});

const port = Number(process.env.PORT || 8787);
server.listen(port, "0.0.0.0", () => {
  console.log(`Xstream catalogue bridge listening on :${port}`);
});
