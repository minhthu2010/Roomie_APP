// B5: tóm tắt điểm đánh giá. Hàm thuần (không gọi DB) để unit test được bằng node --test.

// rows: [{ rating: 1..5, count }] (kết quả GROUP BY rating)
// -> { averageRating: 4.3 | null, ratingCount, distribution: { 1: n, ..., 5: n } }
function summarizeRatings(rows) {
  const distribution = { 1: 0, 2: 0, 3: 0, 4: 0, 5: 0 };
  let ratingCount = 0;
  let sum = 0;
  for (const row of rows) {
    const rating = Number(row.rating);
    const count = Number(row.count);
    if (!Number.isInteger(rating) || rating < 1 || rating > 5 || !(count > 0)) continue;
    distribution[rating] += count;
    ratingCount += count;
    sum += rating * count;
  }
  // Làm tròn 1 chữ số thập phân; chưa có đánh giá thì null (app hiện "Chưa có đánh giá")
  const averageRating = ratingCount ? Math.round((sum / ratingCount) * 10) / 10 : null;
  return { averageRating, ratingCount, distribution };
}

module.exports = { summarizeRatings };
