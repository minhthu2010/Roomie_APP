import { Navigate, Route, Routes } from 'react-router-dom';
import { useAuth } from './auth';
import Layout from './components/Layout';
import Login from './pages/Login';
import Dashboard from './pages/Dashboard';
import QuestionnaireList from './pages/QuestionnaireList';
import QuestionnaireDetail from './pages/QuestionnaireDetail';
import Landmarks from './pages/Landmarks';
import Amenities from './pages/Amenities';
import Faqs from './pages/Faqs';
import Users from './pages/Users';
import ComingSoon from './pages/ComingSoon';

export default function App() {
  const { admin, checking } = useAuth();
  if (checking) return <div className="page-center muted">Đang tải…</div>;
  if (!admin) return <Login />;

  return (
    <Routes>
      <Route element={<Layout />}>
        <Route index element={<Dashboard />} />
        <Route path="questionnaire" element={<QuestionnaireList />} />
        <Route path="questionnaire/:versionId" element={<QuestionnaireDetail />} />
        <Route path="landmarks" element={<Landmarks />} />
        <Route path="amenities" element={<Amenities />} />
        <Route path="faqs" element={<Faqs />} />
        <Route path="users" element={<Users />} />
        <Route path="posts" element={<ComingSoon title="Duyệt bài đăng" />} />
        <Route path="reports" element={<ComingSoon title="Báo cáo vi phạm" />} />
        <Route path="*" element={<Navigate to="/" replace />} />
      </Route>
    </Routes>
  );
}
