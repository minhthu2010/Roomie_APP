// Chạy: node --test test/
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('fs/promises');
const os = require('os');
const path = require('path');
const { readMp4Info } = require('../src/modules/posts/mp4');

// ---------- Dựng file MP4 tối giản ----------

function box(type, ...payloads) {
  const body = Buffer.concat(payloads);
  const header = Buffer.alloc(8);
  header.writeUInt32BE(8 + body.length, 0);
  header.write(type, 4, 'latin1');
  return Buffer.concat([header, body]);
}

// Box dùng size = 1 + largesize 64-bit
function largeBox(type, body) {
  const header = Buffer.alloc(16);
  header.writeUInt32BE(1, 0);
  header.write(type, 4, 'latin1');
  header.writeBigUInt64BE(BigInt(16 + body.length), 8);
  return Buffer.concat([header, body]);
}

function ftyp(brand = 'isom') {
  return box('ftyp', Buffer.from(brand, 'latin1'), Buffer.alloc(4), Buffer.from('isommp41', 'latin1'));
}

function mvhd(version, timescale, duration) {
  if (version === 0) {
    const b = Buffer.alloc(100);
    b.writeUInt32BE(timescale, 12);
    b.writeUInt32BE(duration, 16);
    return box('mvhd', b);
  }
  const b = Buffer.alloc(112);
  b[0] = 1;
  b.writeUInt32BE(timescale, 20);
  b.writeBigUInt64BE(BigInt(duration), 24);
  return box('mvhd', b);
}

function moov(mvhdBox) {
  return box('moov', box('udta', Buffer.alloc(10)), mvhdBox, box('trak', Buffer.alloc(20)));
}

let dir;
test.before(async () => { dir = await fs.mkdtemp(path.join(os.tmpdir(), 'mp4test-')); });
test.after(async () => { await fs.rm(dir, { recursive: true, force: true }); });

async function info(...parts) {
  const file = path.join(dir, `${Math.random().toString(36).slice(2)}.mp4`);
  await fs.writeFile(file, Buffer.concat(parts));
  return readMp4Info(file);
}

// ---------- Test ----------

test('moov ở đầu file (faststart), mvhd version 0', async () => {
  const r = await info(ftyp(), moov(mvhd(0, 1000, 45500)), box('mdat', Buffer.alloc(5000)));
  assert.equal(r.ok, true);
  assert.equal(r.brand, 'isom');
  assert.equal(r.durationSec, 45.5);
});

test('moov ở cuối file (kiểu điện thoại), sau mdat lớn', async () => {
  const r = await info(ftyp('mp42'), box('free', Buffer.alloc(8)), box('mdat', Buffer.alloc(200000)),
    moov(mvhd(0, 600, 600 * 90)));
  assert.equal(r.ok, true);
  assert.equal(r.durationSec, 90);
});

test('mdat dùng largesize 64-bit, moov ở cuối, mvhd version 1', async () => {
  const r = await info(ftyp(), largeBox('mdat', Buffer.alloc(3000)), moov(mvhd(1, 90000, 90000 * 121)));
  assert.equal(r.ok, true);
  assert.equal(r.durationSec, 121);
});

test('mdat size = 0 (kéo tới hết file) mà moov ở trước vẫn đọc được', async () => {
  const mdat0 = Buffer.concat([Buffer.from([0, 0, 0, 0]), Buffer.from('mdat', 'latin1'), Buffer.alloc(100)]);
  const r = await info(ftyp(), moov(mvhd(0, 1, 30)), mdat0);
  assert.equal(r.ok, true);
  assert.equal(r.durationSec, 30);
});

test('brand qt (file .mov đổi đuôi) bị từ chối', async () => {
  const r = await info(ftyp('qt  '), moov(mvhd(0, 1000, 5000)));
  assert.deepEqual(r, { ok: false, reason: 'quicktime' });
});

test('không có ftyp ở đầu file', async () => {
  const r = await info(box('wide', Buffer.alloc(0)), box('mdat', Buffer.alloc(100)), moov(mvhd(0, 1000, 5000)));
  assert.deepEqual(r, { ok: false, reason: 'not_mp4' });
});

test('thiếu moov (tải lên chưa hết)', async () => {
  const r = await info(ftyp(), box('mdat', Buffer.alloc(100)));
  assert.deepEqual(r, { ok: false, reason: 'no_moov' });
});

test('box bị cắt cụt (size vượt quá file)', async () => {
  const full = Buffer.concat([ftyp(), box('mdat', Buffer.alloc(1000)), moov(mvhd(0, 1000, 5000))]);
  const r = await info(full.subarray(0, full.length - 50));
  assert.equal(r.ok, false);
});

test('timescale = 0 là mvhd hỏng', async () => {
  const r = await info(ftyp(), moov(mvhd(0, 0, 5000)));
  assert.deepEqual(r, { ok: false, reason: 'bad_mvhd' });
});
