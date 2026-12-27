const router = require('express').Router();
const cluster = require('../controllers/cluster.controller');
const { authenticate } = require('../middleware/auth');
const { validateObjectIdParam } = require('../utils/objectId');

router.use(authenticate);

router.get('/:id/clusters', validateObjectIdParam('id'), cluster.clusters);
router.get('/:id/insights', validateObjectIdParam('id'), cluster.insights);

module.exports = router;
