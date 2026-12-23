const api = require("./_lib/bstation");
const respond = require("./_lib/respond");
module.exports = (req, res) => respond(res, () => api.playurl(req.query.id || "", String(req.query.type || "ugc") === "ogv", Number(req.query.quality || 64)));