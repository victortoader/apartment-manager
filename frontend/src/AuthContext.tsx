import React, { createContext, useContext, useState, useEffect } from 'react';
import type { AuthUser, Role } from './types';

const API = import.meta.env.VITE_API_URL || '';

/** Body of POST /api/auth/login. */
interface LoginResponse {
  token: string;
  id: number;
  username: string;
  role: Role;
  apartmentId?: number | null;
}

export interface AuthHeaders {
  Authorization: string;
  [header: string]: string;
}

export interface AuthContextValue {
  user: AuthUser | null;
  token: string | null;
  login: (username: string, password: string) => Promise<LoginResponse>;
  logout: () => void;
  authHeader: () => AuthHeaders;
  loading: boolean;
  isAuthenticated: boolean;
  unreadTickets: number;
  fetchUnreadCount: () => Promise<void>;
}

const AuthContext = createContext<AuthContextValue | null>(null);

export function AuthProvider({ children }: { children: React.ReactNode }) {
  const [user, setUser] = useState<AuthUser | null>(null);
  const [token, setToken] = useState<string | null>(localStorage.getItem('token'));
  const [loading, setLoading] = useState(true);
  const [unreadTickets, setUnreadTickets] = useState(0);

  useEffect(() => {
    if (token) {
      fetch(`${API}/api/auth/me`, {
        headers: { 'Authorization': `Bearer ${token}` }
      })
        .then(res => {
          if (res.ok) return res.json() as Promise<AuthUser>;
          throw new Error();
        })
        .then(data => setUser(data))
        .catch(() => {
          localStorage.removeItem('token');
          setToken(null);
        })
        .finally(() => setLoading(false));
    } else {
      setLoading(false);
    }
  }, [token]);

  const login = async (username: string, password: string): Promise<LoginResponse> => {
    const res = await fetch(`${API}/api/auth/login`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ username, password })
    });

    if (!res.ok) {
      const data: { error?: string } = await res.json();
      throw new Error(data.error || 'Login failed');
    }

    const data: LoginResponse = await res.json();
    localStorage.setItem('token', data.token);
    setToken(data.token);
    setUser({ id: data.id, username: data.username, role: data.role, apartmentId: data.apartmentId });
    return data;
  };

  const logout = () => {
    localStorage.removeItem('token');
    setToken(null);
    setUser(null);
  };

  const authHeader = (): AuthHeaders => ({
    'Authorization': `Bearer ${token}`
  });

  const fetchUnreadCount = async () => {
    if (!token) return;
    const role = user?.role;
    if (role !== 'OWNER' && role !== 'ADMIN') return;
    try {
      const res = await fetch(`${API}/api/tickets/unread/count`, {
        headers: { 'Authorization': `Bearer ${token}` }
      });
      if (res.ok) {
        const data: { count: number } = await res.json();
        setUnreadTickets(data.count);
      }
    } catch (e) {}
  };

  return (
    <AuthContext.Provider value={{ user, token, login, logout, authHeader, loading, isAuthenticated: !!token && !!user, unreadTickets, fetchUnreadCount }}>
      {children}
    </AuthContext.Provider>
  );
}

export function useAuth(): AuthContextValue {
  const context = useContext(AuthContext);
  if (!context) throw new Error('useAuth must be used inside <AuthProvider>');
  return context;
}
