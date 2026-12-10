import { createContext, useContext } from 'react';
import { ApiError } from '../warehouse/api';

export type UserProfile = {
  id: number | null;
  subject: string;
  username: string;
  email: string | null;
  displayName: string;
  active: boolean;
  mustChangePassword: boolean;
  roles: string[];
  permissions: string[];
  warehouseIds: number[];
  projectIds: number[];
  source: 'local' | 'development' | 'oidc';
};

export type AuthResponse = {
  accessToken: string;
  tokenType: string;
  expiresIn: number;
  user: UserProfile;
};

export type RoleSummary = {
  id: number;
  code: string;
  name: string;
  description: string | null;
  systemRole: boolean;
  active: boolean;
  version: number;
  updatedAt: string;
};

export type RoleDetail = RoleSummary & {
  createdAt: string;
  permissionCodes: string[];
};

export type PermissionItem = {
  id: number;
  code: string;
  name: string;
  description: string;
  module: string;
};

export type UserSummary = {
  id: number;
  subject: string;
  username: string;
  email: string;
  displayName: string;
  active: boolean;
  mustChangePassword: boolean;
  version: number;
  lastLoginAt: string | null;
  roles: string[];
  warehouseIds: number[];
  projectIds: number[];
};

export type UserDetail = {
  id: number;
  subject: string;
  username: string;
  email: string;
  displayName: string;
  active: boolean;
  mustChangePassword: boolean;
  tokenVersion: number;
  version: number;
  lastLoginAt: string | null;
  disabledAt: string | null;
  disabledBy: string | null;
  createdBy: string | null;
  createdAt: string;
  updatedAt: string;
  roles: RoleSummary[];
  permissions: string[];
  warehouseIds: number[];
  projectIds: number[];
};

export type AuthContextValue = {
  profile: UserProfile | null;
  hasPermission: (permission: string) => boolean;
  hasAnyPermission: (...permissions: string[]) => boolean;
  reloadProfile: () => Promise<void>;
  refreshSession?: () => Promise<string | null>;
};

export const AuthContext = createContext<AuthContextValue>({
  profile: null,
  hasPermission: () => false,
  hasAnyPermission: () => false,
  reloadProfile: async () => {},
});

export function useAuth() {
  return useContext(AuthContext);
}

async function parseAuthError(response: Response): Promise<never> {
  const problem = await response.json().catch(() => ({}));
  const detail =
    response.status === 401
      ? problem.detail ?? 'Authentication failed or session expired.'
      : response.status === 403
        ? problem.detail ?? 'You do not have permission to perform this action.'
        : problem.detail ?? 'The request could not be completed.';
  throw new ApiError(response.status, detail, problem.errors);
}

const AUTH_REFRESH_LOCK = 'soledify-auth-refresh';
const AUTH_SESSION_CHANNEL = 'soledify-auth-session';
const REFRESH_TIMEOUT_MS = 12_000;

export type AuthBroadcastEvent = { type: 'LOGOUT' | 'SESSION_ENDED'; reason?: string };

let inFlightRefresh: Promise<AuthResponse> | null = null;

function openAuthChannel(): BroadcastChannel | null {
  if (typeof BroadcastChannel === 'undefined') return null;
  try {
    return new BroadcastChannel(AUTH_SESSION_CHANNEL);
  } catch {
    return null;
  }
}

export function broadcastAuthEvent(event: AuthBroadcastEvent): void {
  const channel = openAuthChannel();
  if (!channel) return;
  try {
    channel.postMessage(event);
  } finally {
    channel.close();
  }
}

export function subscribeAuthEvents(listener: (event: AuthBroadcastEvent) => void): () => void {
  const channel = openAuthChannel();
  if (!channel) return () => undefined;
  channel.onmessage = (message: MessageEvent<AuthBroadcastEvent>) => {
    if (message.data && (message.data.type === 'LOGOUT' || message.data.type === 'SESSION_ENDED')) {
      listener(message.data);
    }
  };
  return () => {
    channel.onmessage = null;
    channel.close();
  };
}

async function withCrossTabAuthLock<T>(operation: () => Promise<T>): Promise<T> {
  if (typeof navigator !== 'undefined' && navigator.locks && typeof navigator.locks.request === 'function') {
    return navigator.locks.request(AUTH_REFRESH_LOCK, { mode: 'exclusive' }, operation);
  }
  return operation();
}

export async function loginRequest(identifier: string, password: string): Promise<AuthResponse> {
  const response = await fetch('/api/auth/login', {
    method: 'POST',
    credentials: 'include',
    headers: {
      'Content-Type': 'application/json',
      'X-Requested-With': 'fetch',
    },
    body: JSON.stringify({ identifier, password }),
  });
  if (!response.ok) {
    return parseAuthError(response);
  }
  return response.json();
}

export async function refreshTokenRequest(): Promise<AuthResponse> {
  if (inFlightRefresh) {
    return inFlightRefresh;
  }
  const pending = withCrossTabAuthLock(async () => {
    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), REFRESH_TIMEOUT_MS);
    try {
      const response = await fetch('/api/auth/refresh', {
        method: 'POST',
        credentials: 'include',
        signal: controller.signal,
        headers: {
          'X-Requested-With': 'fetch',
        },
      });
      if (!response.ok) {
        if (response.status === 401) {
          broadcastAuthEvent({ type: 'SESSION_ENDED', reason: 'expired' });
        }
        return parseAuthError(response);
      }
      return response.json();
    } finally {
      clearTimeout(timer);
    }
  }).finally(() => {
    inFlightRefresh = null;
  });
  inFlightRefresh = pending;
  return pending;
}

export async function logoutRequest(token?: string, allSessions = false): Promise<void> {
  await withCrossTabAuthLock(async () => {
    const headers: Record<string, string> = {
      'Content-Type': 'application/json',
      'X-Requested-With': 'fetch',
    };
    if (token) {
      headers.Authorization = 'Bearer ' + token;
    }
    await fetch('/api/auth/logout', {
      method: 'POST',
      credentials: 'include',
      headers,
      body: JSON.stringify({ allSessions }),
    }).catch(() => undefined);
    broadcastAuthEvent({ type: 'LOGOUT', reason: 'signed-out' });
  });
}

export async function fetchMe(token: string): Promise<UserProfile> {
  const response = await fetch('/api/auth/me', {
    headers: { Authorization: 'Bearer ' + token },
  });
  if (!response.ok) {
    return parseAuthError(response);
  }
  return response.json();
}
