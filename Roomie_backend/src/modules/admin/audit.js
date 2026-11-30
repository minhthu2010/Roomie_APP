const db = require('../../db');

const UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

/**
 * Ghi nhật ký thao tác admin (admin_action_logs).
 * target_id là uuid: id số (landmark, tiện ích, câu hỏi...) thì ghi vào details.id.
 */
async function logAction(client, adminId, actionType, targetType, targetId, details = {}) {
  const isUuid = typeof targetId === 'string' && UUID_RE.test(targetId);
  await (client || db).query(
    `INSERT INTO admin_action_logs (admin_id, action_type, target_type, target_id, details)
     VALUES ($1, $2, $3, $4, $5)`,
    [adminId, actionType, targetType, isUuid ? targetId : null,
      isUuid || targetId == null ? details : { id: targetId, ...details }]);
}

module.exports = { logAction };
