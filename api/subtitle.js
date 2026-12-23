const api = require("./_lib/bstation");
const respond = require("./_lib/respond");
module.exports = (req, res) => respond(res, () => api.subtitle(req.query.id || "", String(req.query.type || "ogv") === "ogv"));