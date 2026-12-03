import { Navigate, Route, Routes } from 'react-router-dom';
import { useAuth } from './auth';
import Layout from './components/Layout';
import Login from './pages/Login';
import Dashboard from './pages/Dashboard';
import QuestionnaireList from './pages/QuestionnaireList';
import QuestionnaireDetail from './pages/QuestionnaireDetail';
import Amenities from './pages/Amenities';
import Users from './pages/Users';
import Posts from './pages/Posts';
import PostDetail from './pages/PostDetail';
import Reports from './pages/Reports';
import ReportDetail from './pages/ReportDetail';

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
        <Route path="amenities" element={<Amenities />} />
        <Route path="users" element={<Users />} />
        <Route path="posts" element={<Posts />} />
        <Route path="posts/:postId" element={<PostDetail />} />
        <Route path="reports" element={<Reports />} />
        <Route path="reports/:reportId" element={<ReportDetail />} />
        <Route path="*" element={<Navigate to="/" replace />} />
      </Route>
    </Routes>
  );
}
