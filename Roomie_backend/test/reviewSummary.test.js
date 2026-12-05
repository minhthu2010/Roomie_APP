// Chạy: node --test test/
const test = require('node:test');
const assert = require('node:assert/strict');
const { summarizeRatings } = require('../src/modules/posts/reviewSummary');

test('chưa có đánh giá: averageRating null, đủ 5 mức = 0', () => {
  assert.deepEqual(summarizeRatings([]), {
    averageRating: null, ratingCount: 0, distribution: { 1: 0, 2: 0, 3: 0, 4: 0, 5: 0 },
  });
});

test('trung bình làm tròn 1 chữ số, phân bố theo mức', () => {
  const r = summarizeRatings([{ rating: 5, count: 2 }, { rating: 4, count: 1 }]);
  assert.equal(r.averageRating, 4.7); // 14 / 3 = 4.666...
  assert.equal(r.ratingCount, 3);
  assert.deepEqual(r.distribution, { 1: 0, 2: 0, 3: 0, 4: 1, 5: 2 });
});

test('nhận giá trị chuỗi từ pg (COUNT, SMALLINT)', () => {
  const r = summarizeRatings([{ rating: '3', count: '4' }, { rating: '1', count: '1' }]);
  assert.equal(r.averageRating, 2.6);
  assert.equal(r.ratingCount, 5);
});

test('bỏ qua dòng không hợp lệ', () => {
  const r = summarizeRatings([{ rating: 0, count: 3 }, { rating: 6, count: 1 }, { rating: 2, count: 0 }, { rating: 2, count: 2 }]);
  assert.deepEqual(r, { averageRating: 2, ratingCount: 2, distribution: { 1: 0, 2: 2, 3: 0, 4: 0, 5: 0 } });
});
