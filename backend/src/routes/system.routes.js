const router = require('express').Router();
const ctrl = require('../controllers/system.controller');
const { systemConfigLimiter } = require('../middleware/rateLimit');

router.put('/docling-url', systemConfigLimiter, ctrl.setDoclingUrl);
router.delete('/docling-url', systemConfigLimiter, ctrl.clearDoclingUrl);
router.get('/docling-status', ctrl.getDoclingStatus);

module.exports = router;
