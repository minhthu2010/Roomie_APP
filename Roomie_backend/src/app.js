const express = require('express');
const cors = require('cors');
const helmet = require('helmet');
const morgan = require('morgan');
const path = require('path');
const fs = require('fs');
const { notFound, errorHandler } = require('./middleware/errorHandler');

const app = express();

app.use(helmet());
app.use(cors());
app.use(express.json({ limit: '1mb' }));
app.use(morgan('dev'));
app.use('/uploads', express.static(path.join(__dirname, '..', 'uploads')));

app.use('/api/v1/health', require('./modules/health/health.routes'));
app.use('/api/v1', require('./modules/accounts'));   // A
app.use('/api/v1', require('./modules/posts'));      // B
app.use('/api/v1', require('./modules/discovery'));  // C
app.use('/api/v1', require('./modules/admin'));      // C: API cho web admin

// Web admin (Roomie_admin, build bằng `npm run build` trong thư mục đó) ở /admin.
// Đường dẫn con (/admin/amenities...) trả về index.html để React tự điều hướng.
const adminDist = path.join(__dirname, '..', '..', 'Roomie_admin', 'dist');
if (fs.existsSync(path.join(adminDist, 'index.html'))) {
  app.use('/admin', express.static(adminDist), (req, res, next) => {
    if (req.method !== 'GET') return next();
    res.sendFile(path.join(adminDist, 'index.html'));
  });
}

app.use(notFound);
app.use(errorHandler);

module.exports = app;