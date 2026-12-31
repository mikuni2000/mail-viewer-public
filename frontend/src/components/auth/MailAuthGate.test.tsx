import { describe, expect, it, vi } from 'vitest';
import { render, screen } from '@testing-library/react';
import type { MailViewerState } from '../../hooks/useMailViewer';
import { MailAuthGate } from './MailAuthGate';

function createViewerStub(overrides: Partial<MailViewerState>): MailViewerState {
  return {
    authChecked: false,
    isLoggedIn: false,
    usernameInput: '',
    setUsernameInput: vi.fn(),
    passwordInput: '',
    setPasswordInput: vi.fn(),
    loginLoading: false,
    loginError: '',
    handleLogin: vi.fn(),
    oauthProviders: [],
    handleOAuthLogin: vi.fn(),
    appLoggedIn: false,
    appUser: null,
    handleLogout: vi.fn(),
    ...overrides,
  } as unknown as MailViewerState;
}

describe('MailAuthGate', () => {
  it('renders loading indicator while auth status is being checked', () => {
    render(
      <MailAuthGate viewer={createViewerStub({ authChecked: false })}>
        <div>Authenticated App</div>
      </MailAuthGate>
    );

    expect(screen.getByText('読み込み中...')).toBeInTheDocument();
    expect(screen.queryByText('Authenticated App')).not.toBeInTheDocument();
  });

  it('renders LoginScreen when checked and not logged in', () => {
    render(
      <MailAuthGate viewer={createViewerStub({ authChecked: true, isLoggedIn: false })}>
        <div>Authenticated App</div>
      </MailAuthGate>
    );

    expect(screen.getByRole('button', { name: /ログイン/ })).toBeInTheDocument();
    expect(screen.queryByText('Authenticated App')).not.toBeInTheDocument();
  });

  it('renders children when authenticated', () => {
    render(
      <MailAuthGate viewer={createViewerStub({ authChecked: true, isLoggedIn: true })}>
        <div>Authenticated App</div>
      </MailAuthGate>
    );

    expect(screen.getByText('Authenticated App')).toBeInTheDocument();
  });
});
