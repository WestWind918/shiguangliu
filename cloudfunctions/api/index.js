'use strict';

/**
 * 时光流（Event Flow）CloudBase HTTP 云函数 `api`
 * 运行环境：Nodejs18.15，监听 9000 端口（CloudBase HTTP 函数约定）。
 *
 * 约定：
 * - 所有业务接口前缀 /api（网关路由 /api -> function:api），函数内同时兼容带/不带 /api 前缀。
 * - 身份只取自 Authorization: Bearer <access_token>，本地用 /auth/v1/certs 公钥验签后取 sub 作为 uid。
 * - 绝不信任请求体/查询参数里自报的 uid。
 * - 不打印、不返回任何请求头、环境变量、token 或密钥。
 */

const http = require('http');
const crypto = require('crypto');
const tcb = require('@cloudbase/node-sdk');
const jwt = require('jsonwebtoken');

const ENV_ID = process.env.TCB_ENV || 'eventflow-d8gyq9t96eed07776';
const AUTH_ORIGIN = `https://${ENV_ID}.api.tcloudbasegateway.com`;
const PORT = Number(process.env.PORT || 9000);
const MAX_BODY_BYTES = 256 * 1024;
const PHOTO_BODY_BYTES = 3 * 1024 * 1024;
const PHOTO_MAX_BYTES = 2 * 1024 * 1024;
// CloudBase COS_URL 签名实际固定 120 秒（maxAge 更大也会被平台钳制为 120s）
const PHOTO_URL_MAX_AGE = 120;
const EXPORT_SCHEMA_VERSION = 8;
// 纪念日类型（M8）：在一起起始日 / 生日 / 约定倒计时 / 其他
const ANNIVERSARY_KINDS = ['TOGETHER', 'BIRTHDAY', 'COUNTDOWN', 'OTHER'];
const ANNIVERSARY_BIRTHDAY_FOR = ['SELF', 'PARTNER'];
const EXPORT_PAGE_SIZE = 100;
const EXPORT_MAX_ITEMS = 5000;
const INVITE_TTL_MS = 24 * 60 * 60 * 1000;
const MAX_MEMBERS = 2;
// M9：悄悄话（密封信）正文上限与资料字段上限
const WHISPER_MAX_LEN = 300;
const PARTNER_NICKNAME_MAX = 16;
// v4.5 帖子轻回应：长按表情白名单（12 个）与评论字数上限（50 字）
const REACTION_EMOJIS = ['❤️', '🥰', '😘', '🤗', '😂', '🥺', '😭', '😍', '👍', '🎉', '🌙', '🍲'];
const COMMENT_MAX_LEN = 50;
const COMMENT_KINDS = ['EMOJI', 'TEXT'];

const app = tcb.init({
  env: ENV_ID,
  accessKey: process.env.CLOUDBASE_APIKEY,
});
const db = app.database();
const _ = db.command;

class ApiError extends Error {
  constructor(status, code, message) {
    super(message || code);
    this.status = status;
    this.code = code;
  }
}

// ---------------------------------------------------------------------------
// JWT 验签（RS256，公钥来源 /auth/v1/certs，带 10 分钟缓存）
// ---------------------------------------------------------------------------

let jwksCache = { keys: new Map(), expiresAt: 0 };

async function loadJwks(force) {
  if (!force && Date.now() < jwksCache.expiresAt && jwksCache.keys.size > 0) {
    return jwksCache.keys;
  }
  const res = await fetch(`${AUTH_ORIGIN}/auth/v1/certs`, {
    headers: { accept: 'application/json' },
  });
  if (!res.ok) {
    throw new ApiError(503, 'AUTH_UNAVAILABLE', '认证服务暂不可用');
  }
  const body = await res.json();
  const keys = new Map();
  for (const jwk of body.keys || []) {
    if (jwk && jwk.kid && jwk.kty === 'RSA') {
      try {
        keys.set(jwk.kid, crypto.createPublicKey({ key: jwk, format: 'jwk' }));
      } catch (_e) {
        // 跳过无法解析的公钥
      }
    }
  }
  jwksCache = { keys, expiresAt: Date.now() + 10 * 60 * 1000 };
  return keys;
}

async function requireUser(req) {
  const header = req.headers.authorization || '';
  const matched = /^Bearer\s+(.+)$/i.exec(header);
  if (!matched) {
    throw new ApiError(401, 'UNAUTHENTICATED', '请先登录');
  }
  const token = matched[1].trim();
  const decoded = jwt.decode(token, { complete: true });
  if (
    !decoded ||
    !decoded.header ||
    decoded.header.alg !== 'RS256' ||
    typeof decoded.header.kid !== 'string'
  ) {
    throw new ApiError(401, 'INVALID_TOKEN', '登录凭证无效');
  }

  let keys = await loadJwks(false);
  let publicKey = keys.get(decoded.header.kid);
  if (!publicKey) {
    keys = await loadJwks(true);
    publicKey = keys.get(decoded.header.kid);
  }
  if (!publicKey) {
    throw new ApiError(401, 'INVALID_TOKEN', '登录凭证无效');
  }

  let payload;
  try {
    payload = jwt.verify(token, publicKey, { algorithms: ['RS256'] });
  } catch (_e) {
    throw new ApiError(401, 'INVALID_TOKEN', '登录凭证已失效，请重新登录');
  }

  if (payload.aud && typeof payload.aud === 'string' && payload.aud !== ENV_ID) {
    throw new ApiError(401, 'INVALID_TOKEN', '登录凭证无效');
  }
  const uid = payload.sub;
  if (!uid || typeof uid !== 'string' || uid === 'anon') {
    throw new ApiError(401, 'INVALID_TOKEN', '登录凭证无效');
  }
  return {
    uid,
    email: typeof payload.email === 'string' ? payload.email : null,
  };
}

// ---------------------------------------------------------------------------
// 通用工具
// ---------------------------------------------------------------------------

function sendJson(res, status, body) {
  const payload = JSON.stringify(body);
  res.writeHead(status, {
    'Content-Type': 'application/json; charset=utf-8',
    'Content-Length': Buffer.byteLength(payload),
    'Cache-Control': 'no-store',
  });
  res.end(payload);
}

function readJsonBody(req, maxBytes = MAX_BODY_BYTES) {
  return new Promise((resolve, reject) => {
    let raw = '';
    let bytes = 0;
    req.on('data', (chunk) => {
      bytes += chunk.length;
      if (bytes > maxBytes) {
        reject(new ApiError(413, 'PAYLOAD_TOO_LARGE', '请求体过大'));
        req.destroy();
        return;
      }
      raw += chunk;
    });
    req.on('end', () => {
      if (!raw) {
        resolve({});
        return;
      }
      try {
        const parsed = JSON.parse(raw);
        if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
          reject(new ApiError(400, 'INVALID_BODY', '请求体必须是 JSON 对象'));
          return;
        }
        resolve(parsed);
      } catch (_e) {
        reject(new ApiError(400, 'INVALID_JSON', '请求体不是合法 JSON'));
      }
    });
    req.on('error', () => reject(new ApiError(400, 'REQUEST_ERROR', '请求读取失败')));
  });
}

const UUID_RE = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const DATE_RE = /^\d{4}-\d{2}-\d{2}$/;

function requireUuid(value, field) {
  if (typeof value !== 'string' || !UUID_RE.test(value)) {
    throw new ApiError(400, 'INVALID_ID', `${field} 必须是合法 UUID`);
  }
  return value.toLowerCase();
}

function requireText(value, field, maxLen) {
  if (typeof value !== 'string') {
    throw new ApiError(400, 'INVALID_FIELD', `${field} 不能为空`);
  }
  const text = value.trim();
  if (!text) {
    throw new ApiError(400, 'INVALID_FIELD', `${field} 不能为空`);
  }
  if (text.length > maxLen) {
    throw new ApiError(400, 'INVALID_FIELD', `${field} 过长（最多 ${maxLen} 字）`);
  }
  return text;
}

function optionalText(value, field, maxLen) {
  if (value === undefined || value === null) return '';
  if (typeof value !== 'string') {
    throw new ApiError(400, 'INVALID_FIELD', `${field} 格式错误`);
  }
  const text = value.trim();
  if (text.length > maxLen) {
    throw new ApiError(400, 'INVALID_FIELD', `${field} 过长（最多 ${maxLen} 字）`);
  }
  return text;
}

function requireDate(value, field) {
  if (typeof value !== 'string' || !DATE_RE.test(value)) {
    throw new ApiError(400, 'INVALID_FIELD', `${field} 必须是 YYYY-MM-DD`);
  }
  const [y, m, d] = value.split('-').map(Number);
  const probe = new Date(Date.UTC(y, m - 1, d));
  if (
    probe.getUTCFullYear() !== y ||
    probe.getUTCMonth() !== m - 1 ||
    probe.getUTCDate() !== d
  ) {
    throw new ApiError(400, 'INVALID_FIELD', `${field} 不是有效日期`);
  }
  return value;
}

function optionalFileIds(value) {
  if (value === undefined || value === null) return [];
  if (!Array.isArray(value)) {
    throw new ApiError(400, 'INVALID_FIELD', 'photoFileIds 必须是数组');
  }
  const ids = [];
  for (const item of value) {
    if (typeof item !== 'string') continue;
    const trimmed = item.trim();
    if (trimmed && trimmed.length <= 512 && !ids.includes(trimmed)) {
      ids.push(trimmed);
    }
    if (ids.length >= 9) break;
  }
  return ids;
}

const PHOTO_TYPES = {
  'image/jpeg': 'jpg',
  'image/png': 'png',
  'image/webp': 'webp',
};

/** 只认文件头魔数，不信任客户端声明的 contentType。 */
function detectImageType(buf) {
  if (buf.length >= 3 && buf[0] === 0xff && buf[1] === 0xd8 && buf[2] === 0xff) return 'image/jpeg';
  if (
    buf.length >= 8 &&
    buf[0] === 0x89 && buf[1] === 0x50 && buf[2] === 0x4e && buf[3] === 0x47 &&
    buf[4] === 0x0d && buf[5] === 0x0a && buf[6] === 0x1a && buf[7] === 0x0a
  ) {
    return 'image/png';
  }
  if (
    buf.length >= 12 &&
    buf.slice(0, 4).toString('latin1') === 'RIFF' &&
    buf.slice(8, 12).toString('latin1') === 'WEBP'
  ) {
    return 'image/webp';
  }
  return null;
}

/** 记录引用的照片必须都已上传且属于当前情侣空间，防止引用别人的 fileId。 */
async function assertPhotosInCouple(coupleId, fileIds) {
  if (!fileIds || fileIds.length === 0) return;
  const res = await db
    .collection('photos')
    .where({ coupleId, fileId: _.in(fileIds) })
    .limit(50)
    .get();
  const found = new Set((res.data || []).map((p) => p.fileId));
  if (fileIds.some((id) => !found.has(id))) {
    throw new ApiError(400, 'INVALID_PHOTO', '照片不存在或不属于当前空间');
  }
}

function hashInviteCode(code) {
  return crypto.createHash('sha256').update(code).digest('hex');
}

function normalizeInviteCode(input) {
  if (typeof input !== 'string') {
    throw new ApiError(400, 'INVALID_INVITE', '请输入邀请码');
  }
  const normalized = input.toUpperCase().replace(/[^A-Z0-9]/g, '');
  if (normalized.length < 6 || normalized.length > 16) {
    throw new ApiError(400, 'INVALID_INVITE', '邀请码格式不正确');
  }
  return normalized;
}

function generateInviteCode() {
  // 去掉易混淆字符（0/O、1/I/L），32 字符集，8 位约 40 bit 熵
  const alphabet = 'ABCDEFGHJKMNPQRSTUVWXYZ23456789';
  const bytes = crypto.randomBytes(8);
  let code = '';
  for (let i = 0; i < 8; i += 1) {
    code += alphabet[bytes[i] % alphabet.length];
  }
  return code;
}

async function findMembership(uid) {
  const res = await db.collection('members').where({ uid }).limit(1).get();
  return (res.data && res.data[0]) || null;
}

async function requireMembership(uid) {
  const membership = await findMembership(uid);
  if (!membership) {
    throw new ApiError(403, 'NO_COUPLE', '还没有加入情侣空间');
  }
  return membership;
}

async function countMembers(coupleId) {
  const res = await db
    .collection('members')
    .where({ coupleId })
    .count();
  return Number(res.total || 0);
}

async function getDocById(collection, id) {
  const res = await db.collection(collection).doc(id).get();
  return (res.data && res.data[0]) || null;
}

// ---------------------------------------------------------------------------
// 业务处理
// ---------------------------------------------------------------------------

async function handleBootstrap(user) {
  const membership = await findMembership(user.uid);
  if (!membership) {
    return { needCouple: true, user: { uid: user.uid } };
  }
  const couple = await getDocById('couples', membership.coupleId);
  const membersRes = await db
    .collection('members')
    .where({ coupleId: membership.coupleId })
    .limit(10)
    .get();
  return {
    needCouple: false,
    user: { uid: user.uid },
    coupleId: membership.coupleId,
    couple: couple
      ? { _id: couple._id, ownerUid: couple.ownerUid, createdAt: couple.createdAt }
      : null,
    members: (membersRes.data || []).map((m) => ({
      uid: m.uid,
      joinedAt: m.joinedAt,
      avatarFileId: m.avatarFileId || '',
      backgroundFileId: m.backgroundFileId || '',
      gender: m.gender || '',
      heightCm: m.heightCm || 0,
    })),
    // 只返回「我自己」给对方设置的称呼，不泄露对方怎么称呼我
    myPartnerNickname: membership.partnerNickname || '',
  };
}

async function handleCoupleCreate(user) {
  const existing = await findMembership(user.uid);
  if (existing) {
    throw new ApiError(409, 'ALREADY_IN_COUPLE', '已经在一个情侣空间里了');
  }
  const now = Date.now();
  let coupleId;
  try {
    const added = await db.collection('couples').add({
      ownerUid: user.uid,
      createdAt: now,
    });
    coupleId = added.id || (added.ids && added.ids[0]);
  } catch (_e) {
    throw new ApiError(500, 'CREATE_FAILED', '创建空间失败，请重试');
  }
  if (!coupleId) {
    throw new ApiError(500, 'CREATE_FAILED', '创建空间失败，请重试');
  }
  try {
    await db.collection('members').add({
      coupleId,
      uid: user.uid,
      joinedAt: now,
    });
  } catch (_e) {
    // members.uid 唯一索引冲突说明并发创建，回滚刚建的空间
    await db.collection('couples').doc(coupleId).remove().catch(() => {});
    throw new ApiError(409, 'ALREADY_IN_COUPLE', '已经在一个情侣空间里了');
  }
  return {
    coupleId,
    couple: { _id: coupleId, ownerUid: user.uid, createdAt: now },
  };
}

async function handleInviteCreate(user) {
  const membership = await requireMembership(user.uid);
  const memberCount = await countMembers(membership.coupleId);
  if (memberCount >= MAX_MEMBERS) {
    throw new ApiError(409, 'COUPLE_FULL', '空间已有两人，不能再邀请');
  }
  const code = generateInviteCode();
  const codeHash = hashInviteCode(code);
  const now = Date.now();
  const expiresAt = now + INVITE_TTL_MS;
  await db.collection('invites').add({
    coupleId: membership.coupleId,
    codeHash,
    createdBy: user.uid,
    createdAt: now,
    expiresAt,
    usedAt: null,
    usedBy: null,
  });
  return { code, expiresAt, ttlHours: 24 };
}

async function handleInviteRedeem(user, body) {
  const code = normalizeInviteCode(body.code);
  const codeHash = hashInviteCode(code);
  const inviteRes = await db
    .collection('invites')
    .where({ codeHash })
    .limit(1)
    .get();
  const invite = (inviteRes.data && inviteRes.data[0]) || null;
  if (!invite) {
    throw new ApiError(404, 'INVITE_NOT_FOUND', '邀请码无效');
  }
  if (invite.usedAt) {
    throw new ApiError(409, 'INVITE_USED', '邀请码已被使用');
  }
  const now = Date.now();
  if (Number(invite.expiresAt) <= now) {
    throw new ApiError(410, 'INVITE_EXPIRED', '邀请码已过期，请让对方重新生成');
  }
  if (invite.createdBy === user.uid) {
    throw new ApiError(400, 'SELF_INVITE', '不能使用自己生成的邀请码');
  }

  const mine = await findMembership(user.uid);
  if (mine) {
    if (mine.coupleId === invite.coupleId) {
      return { coupleId: mine.coupleId, alreadyMember: true };
    }
    throw new ApiError(409, 'ALREADY_IN_COUPLE', '你已经在另一个情侣空间里了');
  }

  const memberCount = await countMembers(invite.coupleId);
  if (memberCount >= MAX_MEMBERS) {
    throw new ApiError(409, 'COUPLE_FULL', '对方空间已有两人');
  }

  // 先占用邀请码（条件更新防止并发重复核销）
  let updatedCount = 0;
  try {
    const updateRes = await db
      .collection('invites')
      .where({ _id: invite._id, usedAt: _.eq(null) })
      .update({ usedAt: now, usedBy: user.uid });
    updatedCount = Number(updateRes.updated || 0);
  } catch (_e) {
    throw new ApiError(500, 'REDEEM_FAILED', '核销失败，请重试');
  }
  if (updatedCount === 0) {
    throw new ApiError(409, 'INVITE_USED', '邀请码已被使用');
  }

  let memberDocId = null;
  try {
    const added = await db.collection('members').add({
      coupleId: invite.coupleId,
      uid: user.uid,
      joinedAt: now,
    });
    memberDocId = added.id || (added.ids && added.ids[0]) || null;
  } catch (_e) {
    // 正在加入另一个空间（members.uid 唯一索引冲突）：释放刚占用的邀请码
    await db
      .collection('invites')
      .doc(invite._id)
      .update({ usedAt: null, usedBy: null })
      .catch(() => {});
    throw new ApiError(409, 'ALREADY_IN_COUPLE', '你已经在另一个情侣空间里了');
  }

  // 并发兜底：两个不同用户同时核销同一空间的多张邀请码时，加入后再数一次成员，
  // 超出上限就回滚本次加入并释放邀请码，保证空间永远不会出现第三个人。
  let finalCount;
  try {
    finalCount = await countMembers(invite.coupleId);
  } catch (_e) {
    finalCount = MAX_MEMBERS + 1;
  }
  if (finalCount > MAX_MEMBERS) {
    if (memberDocId) {
      await db.collection('members').doc(memberDocId).remove().catch(() => {});
    } else {
      await db
        .collection('members')
        .where({ coupleId: invite.coupleId, uid: user.uid })
        .remove()
        .catch(() => {});
    }
    await db
      .collection('invites')
      .doc(invite._id)
      .update({ usedAt: null, usedBy: null })
      .catch(() => {});
    throw new ApiError(409, 'COUPLE_FULL', '对方空间已有两人');
  }

  return { coupleId: invite.coupleId, alreadyMember: false };
}

async function handleTimelineGet(user, url) {
  const membership = await requireMembership(user.uid);
  const sinceRaw = Number(url.searchParams.get('since') || 0);
  const since = Number.isFinite(sinceRaw) && sinceRaw > 0 ? sinceRaw : 0;
  const limitRaw = Number(url.searchParams.get('limit') || 100);
  const limit = Math.min(Math.max(Number.isFinite(limitRaw) ? Math.floor(limitRaw) : 100, 1), 200);

  const condition = { coupleId: membership.coupleId };
  if (since > 0) {
    condition.updatedAt = _.gt(since);
  }
  const res = await db
    .collection('records')
    .where(condition)
    .orderBy('updatedAt', 'desc')
    .limit(limit)
    .get();

  // v4.5：轻回应（表情 + 评论）随帖子一起下发，只给未删除的
  const commentDocs = await fetchAllDocs(
    'comments',
    { coupleId: membership.coupleId, deleted: false },
    'createdAt',
    'asc'
  );
  return {
    coupleId: membership.coupleId,
    records: res.data || [],
    comments: commentDocs.map(commentItem),
    serverTime: Date.now(),
  };
}

async function handleRecordUpsert(user, body) {
  const membership = await requireMembership(user.uid);
  const id = requireUuid(body.id, 'id');
  const content = optionalText(body.content, 'content', 5000);
  const mood = optionalText(body.mood, 'mood', 32);
  const photoFileIds = optionalFileIds(body.photoFileIds);
  if (!content && photoFileIds.length === 0) {
    throw new ApiError(400, 'EMPTY_RECORD', '记录内容和照片不能同时为空');
  }
  await assertPhotosInCouple(membership.coupleId, photoFileIds);
  const date = body.date === undefined || body.date === null || body.date === ''
    ? new Date().toISOString().slice(0, 10)
    : requireDate(body.date, 'date');
  const now = Date.now();

  const existing = await getDocById('records', id);
  if (existing) {
    if (existing.coupleId !== membership.coupleId) {
      throw new ApiError(404, 'NOT_FOUND', '记录不存在');
    }
    if (existing.authorUid !== user.uid) {
      throw new ApiError(403, 'FORBIDDEN', '只能修改自己的记录');
    }
    if (existing.deleted) {
      throw new ApiError(409, 'RECORD_DELETED', '记录已删除');
    }
    const patch = { content, mood, date, photoFileIds, updatedAt: now };
    await db.collection('records').doc(id).update(patch);
    return { record: Object.assign({}, existing, patch) };
  }

  const record = {
    coupleId: membership.coupleId,
    authorUid: user.uid,
    content,
    mood,
    date,
    photoFileIds,
    createdAt: now,
    updatedAt: now,
    deleted: false,
    deletedAt: null,
  };
  await db.collection('records').doc(id).set(record);
  return { record: Object.assign({ _id: id }, record) };
}

async function handleRecordDelete(user, body) {
  const membership = await requireMembership(user.uid);
  const id = requireUuid(body.id, 'id');
  const existing = await getDocById('records', id);
  if (!existing || existing.coupleId !== membership.coupleId) {
    throw new ApiError(404, 'NOT_FOUND', '记录不存在');
  }
  if (existing.authorUid !== user.uid) {
    throw new ApiError(403, 'FORBIDDEN', '只能删除自己的记录');
  }
  if (existing.deleted) {
    return { id, deleted: true, alreadyDeleted: true };
  }
  const now = Date.now();
  await db
    .collection('records')
    .doc(id)
    .update({ deleted: true, deletedAt: now, updatedAt: now });
  return { id, deleted: true, deletedAt: now };
}

// ---------------------------------------------------------------------------
// v4.5 帖子轻回应（comments 集合）：表情 EMOJI + 文字评论 TEXT
// - EMOJI：一人一帖只有一个（_id = recordId_uid）；点同一个取消（直接移除），点别的直接换
// - TEXT：客户端 UUID 幂等，1..50 字，发出后不能改，仅作者本人可软删
// ---------------------------------------------------------------------------

function commentItem(doc) {
  return {
    _id: doc._id,
    coupleId: doc.coupleId,
    recordId: doc.recordId,
    authorUid: doc.authorUid,
    kind: doc.kind === 'EMOJI' ? 'EMOJI' : 'TEXT',
    emoji: doc.emoji || '',
    content: doc.kind === 'EMOJI' ? '' : (doc.content || ''),
    createdAt: doc.createdAt || 0,
    updatedAt: doc.updatedAt || 0,
    deleted: Boolean(doc.deleted),
    deletedAt: doc.deletedAt === undefined ? null : doc.deletedAt,
  };
}

function emojiReactionId(recordId, uid) {
  return `${recordId}_${uid}`;
}

async function requireActiveRecordInCouple(coupleId, recordId) {
  const record = await getDocById('records', recordId);
  if (!record || record.coupleId !== coupleId || record.deleted) {
    throw new ApiError(404, 'NOT_FOUND', '记录不存在');
  }
  return record;
}

async function handleCommentCreate(user, body) {
  const membership = await requireMembership(user.uid);
  const recordId = requireUuid(body.recordId, 'recordId');
  const kind = body.kind;
  if (!COMMENT_KINDS.includes(kind)) {
    throw new ApiError(400, 'INVALID_FIELD', 'kind 不合法');
  }
  await requireActiveRecordInCouple(membership.coupleId, recordId);
  const now = Date.now();

  if (kind === 'EMOJI') {
    const emoji = typeof body.emoji === 'string' ? body.emoji.trim() : '';
    if (!REACTION_EMOJIS.includes(emoji)) {
      throw new ApiError(400, 'INVALID_EMOJI', '不支持的表情');
    }
    const id = emojiReactionId(recordId, user.uid);
    const existing = await getDocById('comments', id);
    if (existing && existing.coupleId !== membership.coupleId) {
      throw new ApiError(409, 'REACTION_CONFLICT', '回应冲突，请重试');
    }
    if (existing && !existing.deleted && existing.emoji === emoji) {
      await db.collection('comments').doc(id).remove();
      return { action: 'removed', recordId, emoji };
    }
    const doc = {
      coupleId: membership.coupleId,
      recordId,
      authorUid: user.uid,
      kind: 'EMOJI',
      emoji,
      content: '',
      createdAt: existing && existing.createdAt ? existing.createdAt : now,
      updatedAt: now,
      deleted: false,
      deletedAt: null,
    };
    await db.collection('comments').doc(id).set(doc);
    return {
      action: existing && !existing.deleted ? 'switched' : 'added',
      comment: commentItem(Object.assign({ _id: id }, doc)),
    };
  }

  // TEXT 评论：同 id 重试幂等返回已有记录
  const id = requireUuid(body.id, 'id');
  const content = requireText(body.content, 'content', COMMENT_MAX_LEN);
  const existing = await getDocById('comments', id);
  if (existing) {
    if (existing.coupleId !== membership.coupleId || existing.authorUid !== user.uid) {
      throw new ApiError(409, 'COMMENT_CONFLICT', '评论标识冲突，请重试');
    }
    if (existing.deleted) {
      throw new ApiError(409, 'COMMENT_DELETED', '评论已删除');
    }
    return { comment: commentItem(existing) };
  }
  const doc = {
    coupleId: membership.coupleId,
    recordId,
    authorUid: user.uid,
    kind: 'TEXT',
    emoji: '',
    content,
    createdAt: now,
    updatedAt: now,
    deleted: false,
    deletedAt: null,
  };
  await db.collection('comments').doc(id).set(doc);
  return { comment: commentItem(Object.assign({ _id: id }, doc)) };
}

async function handleCommentDelete(user, body) {
  const membership = await requireMembership(user.uid);
  const rawId = typeof body.id === 'string' ? body.id.trim() : '';
  if (!rawId || rawId.length > 120) {
    throw new ApiError(400, 'INVALID_ID', 'id 不合法');
  }
  const existing = await getDocById('comments', rawId);
  if (!existing || existing.coupleId !== membership.coupleId) {
    throw new ApiError(404, 'NOT_FOUND', '评论不存在');
  }
  if (existing.authorUid !== user.uid) {
    throw new ApiError(403, 'FORBIDDEN', '只能删除自己的评论');
  }
  if (existing.deleted) {
    return { id: rawId, deleted: true, alreadyDeleted: true };
  }
  const now = Date.now();
  await db
    .collection('comments')
    .doc(rawId)
    .update({ deleted: true, deletedAt: now, updatedAt: now });
  return { id: rawId, deleted: true, deletedAt: now };
}

async function handleAnniversariesGet(user) {
  const membership = await requireMembership(user.uid);
  const res = await db
    .collection('anniversaries')
    .where({ coupleId: membership.coupleId, deleted: false })
    .orderBy('date', 'asc')
    .limit(200)
    .get();
  return {
    coupleId: membership.coupleId,
    anniversaries: res.data || [],
    serverTime: Date.now(),
  };
}

function parseAnniversaryKind(value) {
  if (value === undefined || value === null || value === '') return 'OTHER';
  if (typeof value !== 'string' || !ANNIVERSARY_KINDS.includes(value)) {
    throw new ApiError(400, 'INVALID_FIELD', 'kind 不合法');
  }
  return value;
}

/** 生日归属：SELF=自己，PARTNER=对方；旧数据/缺省按 PARTNER。仅 BIRTHDAY 有意义。 */
function parseBirthdayFor(value) {
  if (value === undefined || value === null || value === '') return 'PARTNER';
  if (typeof value !== 'string' || !ANNIVERSARY_BIRTHDAY_FOR.includes(value)) {
    throw new ApiError(400, 'INVALID_FIELD', 'birthdayFor 不合法');
  }
  return value;
}

/** 一个情侣空间只允许一条有效的「在一起起始日」（TOGETHER）。 */
async function ensureSingleTogether(coupleId, selfId) {
  const res = await db
    .collection('anniversaries')
    .where({ coupleId, kind: 'TOGETHER', deleted: false })
    .limit(5)
    .get();
  const others = (res.data || []).filter((item) => item._id !== selfId);
  if (others.length > 0) {
    throw new ApiError(409, 'TOGETHER_EXISTS', '已经有在一起纪念日了');
  }
}

async function handleAnniversaryUpsert(user, body) {
  const membership = await requireMembership(user.uid);
  const id = requireUuid(body.id, 'id');
  const title = requireText(body.title, 'title', 100);
  const date = requireDate(body.date, 'date');
  const kind = parseAnniversaryKind(body.kind);
  const birthdayFor = kind === 'BIRTHDAY' ? parseBirthdayFor(body.birthdayFor) : '';
  // 类型决定重复规则：在一起/生日按年重复，倒计时一次性；其他沿用用户选择
  const requestedRepeat = body.repeatYearly === undefined ? false : Boolean(body.repeatYearly);
  const repeatYearly =
    kind === 'TOGETHER' || kind === 'BIRTHDAY'
      ? true
      : kind === 'COUNTDOWN'
        ? false
        : requestedRepeat;
  const now = Date.now();

  const existing = await getDocById('anniversaries', id);
  if (existing) {
    if (existing.coupleId !== membership.coupleId) {
      throw new ApiError(404, 'NOT_FOUND', '纪念日不存在');
    }
    if (existing.ownerUid !== user.uid) {
      throw new ApiError(403, 'FORBIDDEN', '只能修改自己创建的纪念日');
    }
    if (existing.deleted) {
      throw new ApiError(409, 'ANNIVERSARY_DELETED', '纪念日已删除');
    }
    if (kind === 'TOGETHER') {
      await ensureSingleTogether(membership.coupleId, id);
    }
    const patch = { title, date, repeatYearly, kind, birthdayFor, updatedAt: now };
    await db.collection('anniversaries').doc(id).update(patch);
    return { anniversary: Object.assign({}, existing, patch) };
  }

  if (kind === 'TOGETHER') {
    await ensureSingleTogether(membership.coupleId, id);
  }
  const doc = {
    coupleId: membership.coupleId,
    ownerUid: user.uid,
    title,
    date,
    repeatYearly,
    kind,
    birthdayFor,
    createdAt: now,
    updatedAt: now,
    deleted: false,
  };
  await db.collection('anniversaries').doc(id).set(doc);
  return { anniversary: Object.assign({ _id: id }, doc) };
}

async function handleAnniversaryDelete(user, body) {
  const membership = await requireMembership(user.uid);
  const id = requireUuid(body.id, 'id');
  const existing = await getDocById('anniversaries', id);
  if (!existing || existing.coupleId !== membership.coupleId) {
    throw new ApiError(404, 'NOT_FOUND', '纪念日不存在');
  }
  if (existing.ownerUid !== user.uid) {
    throw new ApiError(403, 'FORBIDDEN', '只能删除自己创建的纪念日');
  }
  if (existing.deleted) {
    return { id, deleted: true, alreadyDeleted: true };
  }
  const now = Date.now();
  await db
    .collection('anniversaries')
    .doc(id)
    .update({ deleted: true, deletedAt: now, updatedAt: now });
  return { id, deleted: true, deletedAt: now };
}

/** 上传照片：客户端压缩后以 base64 JSON 提交，云函数管理员身份写私有云存储并登记归属。 */
async function handlePhotoUpload(user, body) {
  const membership = await requireMembership(user.uid);
  // 客户端可带 uploadId：网络超时重试同一张图时幂等返回，不产生重复文件/记录
  let uploadId = null;
  if (body.uploadId !== undefined && body.uploadId !== null && body.uploadId !== '') {
    uploadId = requireUuid(body.uploadId, 'uploadId');
    const existingPhoto = await getDocById('photos', uploadId);
    if (existingPhoto) {
      if (existingPhoto.coupleId !== membership.coupleId || existingPhoto.ownerUid !== user.uid) {
        throw new ApiError(409, 'UPLOAD_CONFLICT', '上传标识冲突，请重试');
      }
      return {
        fileId: existingPhoto.fileId,
        contentType: existingPhoto.contentType,
        size: existingPhoto.size,
        createdAt: existingPhoto.createdAt,
      };
    }
  }
  const rawInput = typeof body.base64 === 'string' ? body.base64.trim() : '';
  if (!rawInput) {
    throw new ApiError(400, 'EMPTY_PHOTO', '图片内容不能为空');
  }
  const base64 = rawInput.replace(/^data:image\/[a-z0-9.+-]+;base64,/i, '');
  if (!/^[A-Za-z0-9+/]+={0,2}$/.test(base64)) {
    throw new ApiError(400, 'INVALID_PHOTO', '图片数据格式不正确');
  }
  const approxBytes = Math.floor((base64.length * 3) / 4);
  if (approxBytes > PHOTO_MAX_BYTES + 3) {
    throw new ApiError(413, 'PHOTO_TOO_LARGE', '照片超过 2MB，请压缩后再试');
  }
  const buf = Buffer.from(base64, 'base64');
  if (buf.length === 0) {
    throw new ApiError(400, 'EMPTY_PHOTO', '图片内容不能为空');
  }
  if (buf.length > PHOTO_MAX_BYTES) {
    throw new ApiError(413, 'PHOTO_TOO_LARGE', '照片超过 2MB，请压缩后再试');
  }
  const detected = detectImageType(buf);
  if (!detected || !PHOTO_TYPES[detected]) {
    throw new ApiError(400, 'INVALID_PHOTO', '仅支持 JPEG / PNG / WebP 图片');
  }
  const ext = PHOTO_TYPES[detected];
  const cloudPath = `photos/${membership.coupleId}/${uploadId || crypto.randomUUID()}.${ext}`;
  let uploaded;
  try {
    uploaded = await app.uploadFile({ cloudPath, fileContent: buf });
  } catch (_e) {
    throw new ApiError(500, 'UPLOAD_FAILED', '照片上传失败，请重试');
  }
  if (!uploaded || !uploaded.fileID) {
    throw new ApiError(500, 'UPLOAD_FAILED', '照片上传失败，请重试');
  }
  const now = Date.now();
  const photo = {
    fileId: uploaded.fileID,
    coupleId: membership.coupleId,
    ownerUid: user.uid,
    contentType: detected,
    size: buf.length,
    cloudPath,
    createdAt: now,
  };
  try {
    if (uploadId) {
      await db.collection('photos').doc(uploadId).set(photo);
    } else {
      await db.collection('photos').add(photo);
    }
  } catch (_e) {
    await app.deleteFile({ fileList: [uploaded.fileID] }).catch(() => {});
    throw new ApiError(500, 'UPLOAD_FAILED', '照片上传失败，请重试');
  }
  return {
    fileId: uploaded.fileID,
    contentType: detected,
    size: buf.length,
    createdAt: now,
  };
}

/** 取限时下载链接：必须属于当前用户的情侣空间，任一 fileId 越权即整体拒绝。 */
async function handlePhotoDownloadUrls(user, body) {
  const membership = await requireMembership(user.uid);
  const input = body.fileIds;
  if (!Array.isArray(input) || input.length === 0) {
    throw new ApiError(400, 'INVALID_FIELD', 'fileIds 不能为空');
  }
  const fileIds = [];
  for (const item of input) {
    if (typeof item !== 'string') {
      throw new ApiError(400, 'INVALID_FIELD', 'fileIds 格式错误');
    }
    const id = item.trim();
    if (!id || id.length > 512) {
      throw new ApiError(400, 'INVALID_FIELD', 'fileIds 格式错误');
    }
    if (!fileIds.includes(id)) fileIds.push(id);
    if (fileIds.length > 20) {
      throw new ApiError(400, 'INVALID_FIELD', '一次最多请求 20 张照片');
    }
  }
  const res = await db
    .collection('photos')
    .where({ coupleId: membership.coupleId, fileId: _.in(fileIds) })
    .limit(50)
    .get();
  const owned = res.data || [];
  const found = new Set(owned.map((p) => p.fileId));
  if (fileIds.some((id) => !found.has(id))) {
    throw new ApiError(403, 'PHOTO_FORBIDDEN', '无权访问该照片');
  }
  const maxAgeRaw = Number(body.maxAge);
  const maxAge = Number.isFinite(maxAgeRaw) && maxAgeRaw >= 1
    ? Math.min(Math.floor(maxAgeRaw), PHOTO_URL_MAX_AGE)
    : PHOTO_URL_MAX_AGE;
  let result;
  try {
    result = await app.getTempFileURL({
      fileList: owned.map((p) => ({ fileID: p.fileId, maxAge, urlType: 'COS_URL' })),
    });
  } catch (_e) {
    throw new ApiError(502, 'URL_FAILED', '获取照片访问链接失败，请重试');
  }
  const now = Date.now();
  const urls = [];
  for (const item of result.fileList || []) {
    if (item.code !== 'SUCCESS' || !item.tempFileURL) {
      throw new ApiError(502, 'URL_FAILED', '获取照片访问链接失败，请重试');
    }
    let expiresAt = now + maxAge * 1000;
    try {
      // COS 签名链接自带 q-sign-time=start;end，按真实签名到期时间返回（平台可能钳制 TTL）
      const st = (new URL(item.tempFileURL).searchParams.get('q-sign-time') || '').split(';');
      const end = Number(st[1]);
      if (Number.isFinite(end) && end > 0) expiresAt = end * 1000;
    } catch (_e) {
      // 保留保守估计
    }
    urls.push({ fileId: item.fileID, url: item.tempFileURL, expiresAt });
  }
  if (urls.length !== owned.length) {
    throw new ApiError(502, 'URL_FAILED', '获取照片访问链接失败，请重试');
  }
  return {
    urls,
    requestedMaxAge: maxAge,
    serverTime: now,
  };
}

// ---------------------------------------------------------------------------
// 资料（M9）：头像 / 名片背景 / 对 TA 的称呼（只改自己，称呼只返回给自己）
// ---------------------------------------------------------------------------

async function handleProfileUpdate(user, body) {
  const membership = await requireMembership(user.uid);
  const patch = {};
  if (Object.prototype.hasOwnProperty.call(body, 'partnerNickname')) {
    patch.partnerNickname = optionalText(
      body.partnerNickname,
      'partnerNickname',
      PARTNER_NICKNAME_MAX
    );
  }
  for (const field of ['avatarFileId', 'backgroundFileId']) {
    if (!Object.prototype.hasOwnProperty.call(body, field)) continue;
    const raw = body[field];
    if (raw === null || raw === undefined || raw === '') {
      patch[field] = '';
    } else if (typeof raw === 'string' && raw.trim().length > 0 && raw.trim().length <= 512) {
      const fileId = raw.trim();
      await assertPhotosInCouple(membership.coupleId, [fileId]);
      patch[field] = fileId;
    } else {
      throw new ApiError(400, 'INVALID_FIELD', `${field} 格式错误`);
    }
  }
  // v4.3 纸片小人形象：gender = 'M'（男生）/ 'F'（女生）/ ''（中性默认）；heightCm = 0（用默认 170）或 140..210
  if (Object.prototype.hasOwnProperty.call(body, 'gender')) {
    const g = body.gender;
    if (g !== 'M' && g !== 'F' && g !== '') {
      throw new ApiError(400, 'INVALID_FIELD', 'gender 只能是 M、F 或空');
    }
    patch.gender = g;
  }
  if (Object.prototype.hasOwnProperty.call(body, 'heightCm')) {
    const h = body.heightCm;
    if (!Number.isInteger(h) || (h !== 0 && (h < 140 || h > 210))) {
      throw new ApiError(400, 'INVALID_FIELD', '身高需在 140–210cm 之间');
    }
    patch.heightCm = h;
  }
  if (Object.keys(patch).length === 0) {
    throw new ApiError(400, 'INVALID_FIELD', '没有要更新的资料');
  }
  patch.updatedAt = Date.now();
  await db.collection('members').doc(membership._id).update(patch);
  return {
    avatarFileId: patch.avatarFileId !== undefined ? patch.avatarFileId : (membership.avatarFileId || ''),
    backgroundFileId: patch.backgroundFileId !== undefined ? patch.backgroundFileId : (membership.backgroundFileId || ''),
    partnerNickname: patch.partnerNickname !== undefined ? patch.partnerNickname : (membership.partnerNickname || ''),
    gender: patch.gender !== undefined ? patch.gender : (membership.gender || ''),
    heightCm: patch.heightCm !== undefined ? patch.heightCm : (membership.heightCm || 0),
  };
}

// ---------------------------------------------------------------------------
// 悄悄话（M9）：写的人定时锁，收件人必须到点后主动「拆」，未拆前服务端不下发正文/图片
// ---------------------------------------------------------------------------

function whisperFull(doc) {
  return {
    _id: doc._id,
    coupleId: doc.coupleId,
    authorUid: doc.authorUid,
    recipientUid: doc.recipientUid,
    content: doc.content || '',
    photoFileId: doc.photoFileId || '',
    unlockAt: Number(doc.unlockAt) || 0,
    openedAt: doc.openedAt === undefined ? null : doc.openedAt,
    createdAt: doc.createdAt || 0,
    updatedAt: doc.updatedAt || 0,
    deleted: Boolean(doc.deleted),
    deletedAt: doc.deletedAt === undefined ? null : doc.deletedAt,
  };
}

async function handleWhispersGet(user) {
  const membership = await requireMembership(user.uid);
  // 已删除的悄悄话也返回（删除留痕）：作者看到原文+已删除；对方只看到「发送了一条悄悄话 · 已删除」
  const res = await db
    .collection('whispers')
    .where({ coupleId: membership.coupleId })
    .orderBy('createdAt', 'desc')
    .limit(100)
    .get();
  const now = Date.now();
  const meta = (w) => ({
    _id: w._id,
    authorUid: w.authorUid,
    recipientUid: w.recipientUid,
    unlockAt: Number(w.unlockAt) || 0,
    openedAt: w.openedAt === undefined ? null : w.openedAt,
    createdAt: w.createdAt || 0,
    updatedAt: w.updatedAt || 0,
    deleted: Boolean(w.deleted),
    deletedAt: w.deletedAt === undefined ? null : w.deletedAt,
  });
  const whispers = (res.data || []).map((w) => {
    const mine = w.authorUid === user.uid;
    if (w.deleted) {
      // 删除后正文/图片永不下发给收件人（含已拆阅过的）；作者本人保留原文与图片
      return Object.assign(meta(w), {
        locked: !mine,
        content: mine ? (w.content || '') : '',
        photoFileId: mine ? (w.photoFileId || '') : '',
      });
    }
    const openedAt = w.openedAt === undefined ? null : w.openedAt;
    // 作者自己始终可见；收件人只有拆封之后才拿到正文/图片
    const locked = !mine && openedAt === null;
    if (locked) {
      return Object.assign(meta(w), {
        openedAt: null,
        locked: true,
        canOpen: now >= Number(w.unlockAt || 0),
        content: '',
        photoFileId: '',
      });
    }
    return Object.assign(whisperFull(w), { locked: false });
  });
  return { coupleId: membership.coupleId, whispers, serverTime: now };
}

async function handleWhisperCreate(user, body) {
  const membership = await requireMembership(user.uid);
  const id = requireUuid(body.id, 'id');
  const content = optionalText(body.content, 'content', WHISPER_MAX_LEN);
  let photoFileId = '';
  if (body.photoFileId !== undefined && body.photoFileId !== null && body.photoFileId !== '') {
    if (typeof body.photoFileId !== 'string' || body.photoFileId.trim().length > 512) {
      throw new ApiError(400, 'INVALID_FIELD', 'photoFileId 格式错误');
    }
    photoFileId = body.photoFileId.trim();
  }
  if (!content && !photoFileId) {
    throw new ApiError(400, 'EMPTY_WHISPER', '悄悄话的内容不能为空');
  }
  await assertPhotosInCouple(membership.coupleId, photoFileId ? [photoFileId] : []);
  const unlockAtRaw = Number(body.unlockAt);
  if (!Number.isFinite(unlockAtRaw) || unlockAtRaw <= 0) {
    throw new ApiError(400, 'INVALID_FIELD', 'unlockAt 必须是毫秒时间戳');
  }
  const unlockAt = Math.floor(unlockAtRaw);
  const now = Date.now();

  const existing = await getDocById('whispers', id);
  if (existing) {
    if (existing.coupleId !== membership.coupleId) {
      throw new ApiError(404, 'NOT_FOUND', '悄悄话不存在');
    }
    if (existing.authorUid !== user.uid) {
      throw new ApiError(403, 'FORBIDDEN', '只能处理自己的悄悄话');
    }
    if (existing.deleted) {
      throw new ApiError(409, 'WHISPER_DELETED', '悄悄话已删除');
    }
    return { whisper: whisperFull(Object.assign({ _id: id }, existing)) };
  }
  if (unlockAt <= now) {
    throw new ApiError(400, 'UNLOCK_IN_PAST', '解锁时间必须晚于现在');
  }
  const membersRes = await db
    .collection('members')
    .where({ coupleId: membership.coupleId })
    .limit(10)
    .get();
  const partner = (membersRes.data || []).find((m) => m.uid !== user.uid);
  if (!partner) {
    throw new ApiError(409, 'NOT_PAIRED', '等对方加入后才能写悄悄话');
  }
  const doc = {
    coupleId: membership.coupleId,
    authorUid: user.uid,
    recipientUid: partner.uid,
    content,
    photoFileId,
    unlockAt,
    openedAt: null,
    createdAt: now,
    updatedAt: now,
    deleted: false,
    deletedAt: null,
  };
  await db.collection('whispers').doc(id).set(doc);
  return { whisper: whisperFull(Object.assign({ _id: id }, doc)) };
}

async function handleWhisperOpen(user, body) {
  const membership = await requireMembership(user.uid);
  const id = requireUuid(body.id, 'id');
  const existing = await getDocById('whispers', id);
  if (!existing || existing.coupleId !== membership.coupleId || existing.deleted) {
    throw new ApiError(404, 'NOT_FOUND', '悄悄话不存在');
  }
  if (existing.authorUid === user.uid) {
    throw new ApiError(403, 'CANNOT_OPEN_OWN', '这是你自己写的悄悄话');
  }
  if (existing.recipientUid !== user.uid) {
    throw new ApiError(403, 'FORBIDDEN', '不能查看别人的悄悄话');
  }
  const now = Date.now();
  const previousOpenedAt = existing.openedAt === undefined ? null : existing.openedAt;
  if (previousOpenedAt === null && now < Number(existing.unlockAt || 0)) {
    throw new ApiError(409, 'WHISPER_LOCKED', '还没到可以拆开的时间');
  }
  let openedAt = previousOpenedAt;
  let updatedAt = existing.updatedAt || 0;
  if (openedAt === null) {
    openedAt = now;
    updatedAt = now;
    await db.collection('whispers').doc(id).update({ openedAt: now, updatedAt: now });
  }
  return {
    whisper: whisperFull(Object.assign({}, existing, { _id: id, openedAt, updatedAt })),
  };
}

async function handleWhisperDelete(user, body) {
  const membership = await requireMembership(user.uid);
  const id = requireUuid(body.id, 'id');
  const existing = await getDocById('whispers', id);
  if (!existing || existing.coupleId !== membership.coupleId) {
    throw new ApiError(404, 'NOT_FOUND', '悄悄话不存在');
  }
  if (existing.authorUid !== user.uid) {
    throw new ApiError(403, 'FORBIDDEN', '只能删除自己写的悄悄话');
  }
  if (existing.deleted) {
    return { id, deleted: true, alreadyDeleted: true };
  }
  // 已拆封（收件人已 open）后不能再删：留下的是「留痕」，未拆封才允许撤回
  if (existing.openedAt !== undefined && existing.openedAt !== null) {
    throw new ApiError(409, 'WHISPER_OPENED', 'TA 已经拆阅了，这封悄悄话不能删除');
  }
  const now = Date.now();
  await db
    .collection('whispers')
    .doc(id)
    .update({ deleted: true, deletedAt: now, updatedAt: now });
  return { id, deleted: true, deletedAt: now };
}

// ---------------------------------------------------------------------------
// v4.2：我们的星空 —— 每日点亮（checkins）
// ---------------------------------------------------------------------------

/** 北京时间的 YYYY-MM-DD（签到只接受今天，允许 ±1 天容忍跨零点/时区误差）。 */
function shanghaiDateString(ms) {
  const d = new Date((ms || Date.now()) + 8 * 60 * 60 * 1000);
  return d.toISOString().slice(0, 10);
}

function checkinId(uid, date) {
  return `${uid}_${date}`;
}

function checkinItem(doc) {
  return {
    id: doc._id,
    uid: doc.uid,
    date: doc.date || '',
    createdAt: doc.createdAt || 0,
  };
}

async function handleCheckinCreate(user, body) {
  const membership = await requireMembership(user.uid);
  const date = requireDate(body.date, 'date');
  const today = shanghaiDateString();
  const serverMs = Date.parse(`${today}T00:00:00Z`);
  const targetMs = Date.parse(`${date}T00:00:00Z`);
  if (Math.abs(targetMs - serverMs) > 24 * 60 * 60 * 1000) {
    throw new ApiError(400, 'CHECKIN_DATE_OUT_OF_RANGE', '只能点亮今天的星星');
  }
  const id = checkinId(user.uid, date);
  const existing = await getDocById('checkins', id);
  if (existing) {
    if (existing.coupleId !== membership.coupleId || existing.uid !== user.uid) {
      throw new ApiError(409, 'CHECKIN_CONFLICT', '签到记录冲突');
    }
    return { checkin: checkinItem(existing), alreadyChecked: true };
  }
  const now = Date.now();
  const doc = {
    coupleId: membership.coupleId,
    uid: user.uid,
    date,
    createdAt: now,
  };
  await db.collection('checkins').doc(id).set(doc);
  return { checkin: checkinItem(Object.assign({ _id: id }, doc)), alreadyChecked: false };
}

async function handleCheckinsGet(user) {
  const membership = await requireMembership(user.uid);
  const docs = await fetchAllDocs('checkins', { coupleId: membership.coupleId }, 'date', 'asc');
  return { checkins: docs.map(checkinItem) };
}

/** 分页取全量文档（单次查询上限 100，避免导出被截断）。 */
async function fetchAllDocs(collection, condition, orderField, orderDir) {
  const all = [];
  let offset = 0;
  while (all.length < EXPORT_MAX_ITEMS) {
    let query = db.collection(collection).where(condition);
    if (orderField) query = query.orderBy(orderField, orderDir || 'asc');
    const res = await query.skip(offset).limit(EXPORT_PAGE_SIZE).get();
    const rows = res.data || [];
    all.push(...rows);
    if (rows.length < EXPORT_PAGE_SIZE) break;
    offset += rows.length;
  }
  return all;
}

/**
 * 导出快照：当前账号所属情侣空间的完整数据（含软删除墓碑，便于忠实还原）。
 * 照片本身不经过云函数，客户端按 photos[].fileId 换限时链接后自行打包原图。
 */
async function handleExport(user) {
  const membership = await requireMembership(user.uid);
  const coupleId = membership.coupleId;
  const couple = await getDocById('couples', coupleId);
  const [members, records, anniversaries, photos, whispers, checkins, comments] = await Promise.all([
    fetchAllDocs('members', { coupleId }, 'joinedAt', 'asc'),
    fetchAllDocs('records', { coupleId }, 'createdAt', 'asc'),
    fetchAllDocs('anniversaries', { coupleId }, 'date', 'asc'),
    fetchAllDocs('photos', { coupleId }, 'createdAt', 'asc'),
    fetchAllDocs('whispers', { coupleId }, 'createdAt', 'asc'),
    fetchAllDocs('checkins', { coupleId }, 'date', 'asc'),
    fetchAllDocs('comments', { coupleId }, 'createdAt', 'asc'),
  ]);
  const now = Date.now();
  const recordItems = records.map((r) => ({
    id: r._id,
    authorUid: r.authorUid,
    content: r.content || '',
    mood: r.mood || '',
    date: r.date || '',
    photoFileIds: Array.isArray(r.photoFileIds) ? r.photoFileIds : [],
    createdAt: r.createdAt || 0,
    updatedAt: r.updatedAt || 0,
    deleted: Boolean(r.deleted),
    deletedAt: r.deletedAt === undefined ? null : r.deletedAt,
  }));
  const anniversaryItems = anniversaries.map((a) => {
    const kind = ANNIVERSARY_KINDS.includes(a.kind) ? a.kind : 'OTHER';
    return {
      id: a._id,
      ownerUid: a.ownerUid,
      title: a.title || '',
      date: a.date || '',
      repeatYearly: Boolean(a.repeatYearly),
      kind,
      // 生日归属：SELF=自己 / PARTNER=对方；非生日为空串
      birthdayFor: kind === 'BIRTHDAY' ? (a.birthdayFor === 'SELF' ? 'SELF' : 'PARTNER') : '',
      createdAt: a.createdAt || 0,
      updatedAt: a.updatedAt || 0,
      deleted: Boolean(a.deleted),
      deletedAt: a.deletedAt === undefined ? null : a.deletedAt,
    };
  });
  const photoItems = photos.map((p) => ({
    id: p._id,
    fileId: p.fileId,
    contentType: p.contentType || '',
    size: p.size || 0,
    ownerUid: p.ownerUid || '',
    createdAt: p.createdAt || 0,
  }));
  // 悄悄话导出规则：自己写的始终有正文/图片；对方写的只有已拆阅且未删除的才有；
  // 已删除的对方悄悄话一律占位（locked=true），与列表接口一致留痕；
  // 不导出 partnerNickname（各自私密的称呼，不扩散给对方）
  const whisperItems = whispers.map((w) => {
    const openedAt = w.openedAt === undefined ? null : w.openedAt;
    const deleted = Boolean(w.deleted);
    const revealed = w.authorUid === user.uid || (openedAt !== null && !deleted);
    return {
      id: w._id,
      authorUid: w.authorUid,
      recipientUid: w.recipientUid,
      unlockAt: w.unlockAt || 0,
      openedAt,
      createdAt: w.createdAt || 0,
      updatedAt: w.updatedAt || 0,
      deleted: Boolean(w.deleted),
      deletedAt: w.deletedAt === undefined ? null : w.deletedAt,
      locked: !revealed,
      content: revealed ? (w.content || '') : '',
      photoFileId: revealed ? (w.photoFileId || '') : '',
    };
  });
  const checkinItems = checkins.map((c) => checkinItem(c));
  const commentItems = comments.map((c) => ({
    id: c._id,
    recordId: c.recordId || '',
    authorUid: c.authorUid || '',
    kind: c.kind === 'EMOJI' ? 'EMOJI' : 'TEXT',
    emoji: c.emoji || '',
    content: c.kind === 'EMOJI' ? '' : (c.content || ''),
    createdAt: c.createdAt || 0,
    updatedAt: c.updatedAt || 0,
    deleted: Boolean(c.deleted),
    deletedAt: c.deletedAt === undefined ? null : c.deletedAt,
  }));
  return {
    schemaVersion: EXPORT_SCHEMA_VERSION,
    app: { name: '时光流', packageName: 'com.eventflow.couple' },
    exportedAt: now,
    exportedByUid: user.uid,
    couple: couple
      ? { id: coupleId, ownerUid: couple.ownerUid, createdAt: couple.createdAt }
      : { id: coupleId, ownerUid: '', createdAt: 0 },
    members: members.map((m) => ({
      uid: m.uid,
      joinedAt: m.joinedAt || 0,
      avatarFileId: m.avatarFileId || '',
      backgroundFileId: m.backgroundFileId || '',
      gender: m.gender || '',
      heightCm: m.heightCm || 0,
    })),
    records: recordItems,
    anniversaries: anniversaryItems,
    photos: photoItems,
    whispers: whisperItems,
    checkins: checkinItems,
    comments: commentItems,
    counts: {
      members: members.length,
      records: recordItems.length,
      recordsActive: recordItems.filter((r) => !r.deleted).length,
      recordsDeleted: recordItems.filter((r) => r.deleted).length,
      anniversaries: anniversaryItems.length,
      anniversariesActive: anniversaryItems.filter((a) => !a.deleted).length,
      anniversariesDeleted: anniversaryItems.filter((a) => a.deleted).length,
      photos: photoItems.length,
      whispers: whisperItems.length,
      whispersLocked: whisperItems.filter((w) => w.locked).length,
      checkins: checkinItems.length,
      comments: commentItems.length,
      commentsDeleted: commentItems.filter((c) => c.deleted).length,
    },
  };
}

// ---------------------------------------------------------------------------
// 路由
// ---------------------------------------------------------------------------

const ROUTES = [
  { method: 'POST', path: '/session/bootstrap', handler: ({ user }) => handleBootstrap(user) },
  { method: 'POST', path: '/couple/create', handler: ({ user }) => handleCoupleCreate(user) },
  { method: 'POST', path: '/invite/create', handler: ({ user }) => handleInviteCreate(user) },
  { method: 'POST', path: '/invite/redeem', handler: ({ user, body }) => handleInviteRedeem(user, body) },
  { method: 'GET', path: '/timeline', handler: ({ user, url }) => handleTimelineGet(user, url) },
  { method: 'POST', path: '/records', handler: ({ user, body }) => handleRecordUpsert(user, body) },
  { method: 'POST', path: '/records/delete', handler: ({ user, body }) => handleRecordDelete(user, body) },
  { method: 'POST', path: '/comments', handler: ({ user, body }) => handleCommentCreate(user, body) },
  { method: 'POST', path: '/comments/delete', handler: ({ user, body }) => handleCommentDelete(user, body) },
  { method: 'GET', path: '/anniversaries', handler: ({ user }) => handleAnniversariesGet(user) },
  { method: 'POST', path: '/anniversaries', handler: ({ user, body }) => handleAnniversaryUpsert(user, body) },
  { method: 'POST', path: '/anniversaries/delete', handler: ({ user, body }) => handleAnniversaryDelete(user, body) },
  { method: 'POST', path: '/photos/upload', handler: ({ user, body }) => handlePhotoUpload(user, body) },
  { method: 'POST', path: '/photos/download-urls', handler: ({ user, body }) => handlePhotoDownloadUrls(user, body) },
  { method: 'POST', path: '/profile', handler: ({ user, body }) => handleProfileUpdate(user, body) },
  { method: 'GET', path: '/whispers', handler: ({ user }) => handleWhispersGet(user) },
  { method: 'POST', path: '/whispers', handler: ({ user, body }) => handleWhisperCreate(user, body) },
  { method: 'POST', path: '/whispers/open', handler: ({ user, body }) => handleWhisperOpen(user, body) },
  { method: 'POST', path: '/whispers/delete', handler: ({ user, body }) => handleWhisperDelete(user, body) },
  { method: 'GET', path: '/checkins', handler: ({ user }) => handleCheckinsGet(user) },
  { method: 'POST', path: '/checkins', handler: ({ user, body }) => handleCheckinCreate(user, body) },
  { method: 'GET', path: '/export', handler: ({ user }) => handleExport(user) },
];

function normalizePath(rawPathname) {
  let path = rawPathname || '/';
  path = path.replace(/\/+$/, '') || '/';
  if (path === '/api') return '/';
  if (path.startsWith('/api/')) return path.slice(4);
  return path;
}

const server = http.createServer(async (req, res) => {
  const startedAt = Date.now();
  let path = '/';
  let status = 200;
  let code = 'OK';
  try {
    const url = new URL(req.url || '/', 'http://127.0.0.1');
    path = normalizePath(url.pathname);

    if (req.method === 'OPTIONS') {
      // 网关负责 CORS；若预检被转发到这里，直接 204
      status = 204;
      res.writeHead(204);
      res.end();
      return;
    }

    if (req.method === 'GET' && (path === '/' || path === '/health')) {
      sendJson(res, 200, {
        ok: true,
        data: { service: 'eventflow-api', time: new Date().toISOString() },
      });
      return;
    }

    const route = ROUTES.find((r) => r.method === req.method && r.path === path);
    if (!route) {
      throw new ApiError(404, 'ROUTE_NOT_FOUND', '接口不存在');
    }

    const user = await requireUser(req);
    const bodyLimit = path === '/photos/upload' ? PHOTO_BODY_BYTES : MAX_BODY_BYTES;
    const body = req.method === 'POST' ? await readJsonBody(req, bodyLimit) : {};
    const data = await route.handler({ req, res, url, user, body });
    sendJson(res, 200, { ok: true, data });
  } catch (err) {
    if (err instanceof ApiError) {
      status = err.status;
      code = err.code;
      if (!res.headersSent) {
        sendJson(res, status, { ok: false, code: err.code, message: err.message });
      }
    } else {
      status = 500;
      code = 'INTERNAL_ERROR';
      // 只记录错误摘要，不打印请求头、body、环境变量或 token
      const summary = err && err.message ? String(err.message).slice(0, 300) : 'unknown';
      console.error(`[api] internal error path=${path} message=${summary}`);
      if (!res.headersSent) {
        sendJson(res, status, {
          ok: false,
          code: 'INTERNAL_ERROR',
          message: '服务器内部错误，请稍后重试',
        });
      }
    }
  } finally {
    console.log(`[api] ${req.method} ${path} -> ${status} ${code} ${Date.now() - startedAt}ms`);
  }
});

server.listen(PORT, '0.0.0.0', () => {
  console.log(`[api] eventflow api listening on ${PORT}`);
});

process.on('unhandledRejection', (reason) => {
  const summary = reason && reason.message ? String(reason.message).slice(0, 300) : 'unknown';
  console.error(`[api] unhandledRejection message=${summary}`);
});
