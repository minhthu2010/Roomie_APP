// B6: đọc thông tin file MP4 trên đĩa (không đọc cả file vào RAM): brand trong box ftyp và thời lượng trong moov/mvhd.
// Duyệt box theo size và seek tới box kế tiếp, nên moov ở đầu hay ở cuối file (video điện thoại thường ở cuối) đều đọc được.
const fs = require('fs/promises');

const QUICKTIME_BRAND = 'qt  ';
const MAX_BOXES = 10000; // chặn file hỏng có quá nhiều box rỗng

async function readAt(fh, position, length) {
  const buf = Buffer.alloc(length);
  const { bytesRead } = await fh.read(buf, 0, length, position);
  return buf.subarray(0, bytesRead);
}

/**
 * Header của box bắt đầu ở pos, phải nằm trong [pos, end). Trả { type, start, headerSize, end } hoặc null nếu hỏng.
 * size = 1: size thật là largesize 64-bit ngay sau type; size = 0: box kéo tới hết vùng chứa (end).
 */
async function readBoxHeader(fh, pos, end) {
  if (end - pos < 8) return null;
  const h = await readAt(fh, pos, 16);
  if (h.length < 8) return null;
  let size = h.readUInt32BE(0);
  const type = h.toString('latin1', 4, 8);
  let headerSize = 8;
  if (size === 1) {
    if (h.length < 16) return null;
    const large = h.readBigUInt64BE(8);
    if (large > BigInt(Number.MAX_SAFE_INTEGER)) return null;
    size = Number(large);
    headerSize = 16;
  } else if (size === 0) {
    size = end - pos;
  }
  if (size < headerSize || pos + size > end) return null;
  return { type, start: pos, headerSize, end: pos + size };
}

// Tìm box con đầu tiên có type trong vùng [start, end)
async function findBox(fh, start, end, type) {
  let pos = start;
  for (let i = 0; pos < end && i < MAX_BOXES; i++) {
    const box = await readBoxHeader(fh, pos, end);
    if (!box) return null;
    if (box.type === type) return box;
    pos = box.end;
  }
  return null;
}

// mvhd: version 0 => [ver+flags 4][ctime 4][mtime 4][timescale 4][duration 4]
//       version 1 => [ver+flags 4][ctime 8][mtime 8][timescale 4][duration 8]
function parseMvhd(body) {
  if (body.length < 1) return null;
  const version = body[0];
  let timescale;
  let duration;
  if (version === 0) {
    if (body.length < 20) return null;
    timescale = body.readUInt32BE(12);
    duration = body.readUInt32BE(16);
  } else if (version === 1) {
    if (body.length < 32) return null;
    timescale = body.readUInt32BE(20);
    duration = Number(body.readBigUInt64BE(24));
  } else {
    return null;
  }
  if (!timescale) return null;
  return duration / timescale;
}

/**
 * Đọc file MP4 ở filePath.
 * Trả { ok: true, brand, durationSec } hoặc { ok: false, reason } với reason:
 *   'not_mp4'   — box đầu không phải ftyp
 *   'quicktime' — brand 'qt  ' (file .mov đổi đuôi)
 *   'no_moov' / 'no_mvhd' / 'bad_mvhd' — không đọc được thời lượng (file hỏng, tải thiếu)
 */
async function readMp4Info(filePath) {
  const fh = await fs.open(filePath, 'r');
  try {
    const { size } = await fh.stat();
    const ftyp = await readBoxHeader(fh, 0, size);
    if (!ftyp || ftyp.type !== 'ftyp') return { ok: false, reason: 'not_mp4' };
    const brand = (await readAt(fh, ftyp.start + ftyp.headerSize, 4)).toString('latin1');
    if (brand === QUICKTIME_BRAND) return { ok: false, reason: 'quicktime' };

    const moov = await findBox(fh, 0, size, 'moov');
    if (!moov) return { ok: false, reason: 'no_moov' };
    const mvhd = await findBox(fh, moov.start + moov.headerSize, moov.end, 'mvhd');
    if (!mvhd) return { ok: false, reason: 'no_mvhd' };
    const bodyLength = Math.min(32, mvhd.end - mvhd.start - mvhd.headerSize);
    const durationSec = parseMvhd(await readAt(fh, mvhd.start + mvhd.headerSize, bodyLength));
    if (durationSec === null || !Number.isFinite(durationSec)) return { ok: false, reason: 'bad_mvhd' };
    return { ok: true, brand, durationSec };
  } finally {
    await fh.close();
  }
}

module.exports = { readMp4Info };
