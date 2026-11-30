import { createContext, useCallback, useContext, useEffect, useState } from 'react';
import { api, ApiError, clearTokens, getTokens, saveTokens, setSessionExpiredHandler } from './api';

const AuthContext = createContext(null);

export function AuthProvider({ children }) {
  const [admin, setAdmin] = useState(null);
  const [checking, setChecking] = useState(true);

  const loadMe = useCallback(async () => {
    const { data } = await api('/admin/me');
    setAdmin(data);
  }, []);

  useEffect(() => {
    setSessionExpiredHandler(() => setAdmin(null));
    if (!getTokens()) {
      setChecking(false);
      return;
    }
    loadMe()
      .catch(() => {
        clearTokens();
        setAdmin(null);
      })
      .finally(() => setChecking(false));
  }, [loadMe]);

  const login = useCallback(async (email, password) => {
    clearTokens();
    const { data } = await api('/auth/login', {
      method: 'POST',
      body: { email, password, deviceLabel: 'Web admin' },
    });
    saveTokens(data);
    try {
      await loadMe();
    } catch (err) {
      clearTokens();
      if (err instanceof ApiError && err.status === 403) {
        throw new ApiError(403, 'FORBIDDEN', 'Tài khoản này không có quyền quản trị');
      }
      throw err;
    }
  }, [loadMe]);

  const logout = useCallback(async () => {
    const t = getTokens();
    if (t && t.refreshToken) {
      await api('/auth/logout', { method: 'POST', body: { refreshToken: t.refreshToken } }).catch(() => {});
    }
    clearTokens();
    setAdmin(null);
  }, []);

  return (
    <AuthContext.Provider value={{ admin, checking, login, logout }}>
      {children}
    </AuthContext.Provider>
  );
}

export function useAuth() {
  return useContext(AuthContext);
}
