const router = require('express').Router();
const lecture = require('../controllers/lecture.controller');
const { authenticate, requireRole } = require('../middleware/auth');
const { validateObjectIdParam } = require('../utils/objectId');

router.use(authenticate);

router.post('/', requireRole('FACULTY'), lecture.create);
router.get('/', lecture.list);
router.post('/join', lecture.join);

router.get('/:id', validateObjectIdParam('id'), lecture.get);
router.patch('/:id', validateObjectIdParam('id'), requireRole('FACULTY'), lecture.update);
router.delete('/:id', validateObjectIdParam('id'), requireRole('FACULTY'), lecture.remove);
router.post('/:id/start', validateObjectIdParam('id'), requireRole('FACULTY'), lecture.start);
router.post('/:id/end', validateObjectIdParam('id'), requireRole('FACULTY'), lecture.end);
router.post('/:id/archive', validateObjectIdParam('id'), requireRole('FACULTY'), lecture.archive);
router.get('/:id/participants', validateObjectIdParam('id'), lecture.participants);
router.get('/:id/timeline', validateObjectIdParam('id'), lecture.timeline);
router.get('/:id/analytics', validateObjectIdParam('id'), lecture.analytics);

module.exports = router;
