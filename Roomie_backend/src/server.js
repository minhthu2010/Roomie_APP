const env = require('./config/env');
const app = require('./app');

const server = app.listen(env.port, () => {
  console.log(`Roomie API chạy tại http://localhost:${env.port}/api/v1`);
});
// B6: upload video (≤ 200MB) trên mạng di động chậm có thể quá 5 phút (mặc định requestTimeout của Node),
// nên cho mỗi request tối đa 15 phút. Request thường vẫn trả lời ngay, chỉ giới hạn trên là đổi.
server.requestTimeout = 15 * 60 * 1000;
require('./modules/posts/jobs').startPostJobs();
