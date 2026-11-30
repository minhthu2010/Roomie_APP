import { useState } from 'react';
import { NavLink, Outlet, useLocation } from 'react-router-dom';
import { useAuth } from '../auth';
import { UiProvider } from './ui';

// Menu bên trái. Mục chưa làm hiện "Sắp có" để nhóm thêm sau.
const MENU = [
  { group: 'Chung', items: [
    { to: '/', label: 'Tổng quan', end: true },
  ] },
  { group: 'Nội dung app', items: [
    { to: '/questionnaire', label: 'Bộ câu hỏi lối sống' },
    { to: '/landmarks', label: 'Trường học & địa điểm' },
    { to: '/amenities', label: 'Tiện ích phòng' },
    { to: '/faqs', label: 'Câu hỏi thường gặp' },
  ] },
  { group: 'Kiểm duyệt', items: [
    { to: '/posts', label: 'Duyệt bài đăng', soon: true },
    { to: '/reports', label: 'Báo cáo vi phạm', soon: true },
    { to: '/users', label: 'Người dùng', soon: true },
  ] },
];

export default function Layout() {
  const { admin, logout } = useAuth();
  const [menuOpen, setMenuOpen] = useState(false);
  const location = useLocation();
  const [lastPath, setLastPath] = useState(location.pathname);
  if (lastPath !== location.pathname) {
    setLastPath(location.pathname);
    setMenuOpen(false);
  }

  return (
    <UiProvider>
      <div className={`shell${menuOpen ? ' menu-open' : ''}`}>
        <aside className="sidebar">
          <div className="brand">
            <span className="brand-mark">R</span>
            <span>Roomie <small>Admin</small></span>
          </div>
          <nav>
            {MENU.map((g) => (
              <div key={g.group} className="nav-group">
                <div className="nav-group-title">{g.group}</div>
                {g.items.map((it) => (
                  <NavLink key={it.to} to={it.to} end={it.end} className={({ isActive }) => `nav-item${isActive ? ' active' : ''}`}>
                    <span>{it.label}</span>
                    {it.soon && <span className="nav-soon">Sắp có</span>}
                  </NavLink>
                ))}
              </div>
            ))}
          </nav>
          <div className="sidebar-foot">
            <div className="who">
              <strong>{admin.displayName || 'Quản trị viên'}</strong>
              <span>{admin.email}</span>
            </div>
            <button className="btn btn-ghost-light" onClick={logout}>Đăng xuất</button>
          </div>
        </aside>
        <div className="scrim" onClick={() => setMenuOpen(false)} />
        <div className="main">
          <header className="topbar">
            <button className="icon-btn menu-btn" onClick={() => setMenuOpen(true)} aria-label="Mở menu">☰</button>
            <span className="topbar-title">Roomie Admin</span>
          </header>
          <main className="content">
            <Outlet />
          </main>
        </div>
      </div>
    </UiProvider>
  );
}
