const api = require("./_lib/bstation");
const respond = require("./_lib/respond");
module.exports = (req, res) => respond(res, () => api.search(String(req.query.q || ""), Number(req.query.page || 1), Number(req.query.size || 20)));