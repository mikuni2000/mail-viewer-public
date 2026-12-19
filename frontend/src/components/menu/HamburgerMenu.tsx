'use client';

import React, { useEffect, useState } from 'react';
import { AccountSession } from '../../types/mail';
import { FontSize, LayoutMode, ThemeMode } from '../../hooks/useAppearance';
import { useMenuDismiss } from '../../hooks/useMenuDismiss';
import { AccountMenuSection } from './AccountMenuSection';
import { AboutModal } from '../modals/AboutModal';
import { LoginHistoryModal } from '../modals/LoginHistoryModal';
import {
  AtSignIcon,
  ChevronRightIcon,
  LogOutIcon,
  MonitorIcon,
  RefreshClearIcon,
  RefreshIcon,
  SlidersIcon,
  SmartphoneIcon,
  UserIcon,
} from '../common/MailIcons';

export interface HamburgerMenuProps {
  variant: 'pc' | 'mobile';
  isLoggedIn: boolean;
  currentFolder: string;
  viewMode: string;
  accounts: AccountSession[];
  activeAccountId: string;
  theme: ThemeMode;
  fontSize: FontSize;
  layoutMode?: LayoutMode;
  setTheme: (theme: ThemeMode) => void;
  setFontSize: (size: FontSize) => void;
  onChangeLayoutMode?: (mode: LayoutMode) => void;
  onRefresh: (clearCache: boolean) => void;
  onSwitchAccount: (accountId: string) => void;
  onRemoveAccount: (accountId: string) => void;
  onOpenAddAccount: () => void;
  onOpenNetworkLog?: () => void;
  desktopNotificationEnabled?: boolean;
  onToggleDesktopNotification?: () => void;
  onSwitchView: () => void;
  switchViewHref: string;
  onLogout: () => void;
}

/**
 * PC版・モバイル版共通のハンバーガーメニューコンポーネント
 */
export function HamburgerMenu({
  variant,
  isLoggedIn,
  currentFolder,
  viewMode,
  accounts,
  activeAccountId,
  theme,
  fontSize,
  layoutMode,
  setTheme,
  setFontSize,
  onChangeLayoutMode,
  onRefresh,
  onSwitchAccount,
  onRemoveAccount,
  onOpenAddAccount,
  onOpenNetworkLog,
  desktopNotificationEnabled = false,
  onToggleDesktopNotification,
  onSwitchView,
  switchViewHref,
  onLogout,
}: HamburgerMenuProps) {
  const [showMenu, setShowMenu] = useState(false);
  const [openSubmenu, setOpenSubmenu] = useState<'display' | 'account' | null>(null);
  const [showAboutModal, setShowAboutModal] = useState(false);
  const [showLoginHistoryModal, setShowLoginHistoryModal] = useState(false);
  const showDisplaySettings = openSubmenu === 'display';
  const showAccountSettings = openSubmenu === 'account';

  const isMobile = variant === 'mobile';
  const p = isMobile ? 'mobile-' : '';

  useEffect(() => {
    if (!showMenu) {
      setOpenSubmenu(null);
    }
  }, [showMenu]);

  const resetTriggerViewMode = isMobile ? viewMode : '';
  useEffect(() => {
    setShowMenu(false);
  }, [currentFolder, isLoggedIn, resetTriggerViewMode]);

  useMenuDismiss({
    isOpen: showMenu,
    onClose: () => setShowMenu(false),
  });

  const renderChevron = (expanded: boolean) => (
    <span
      style={{
        color: 'var(--text-muted)',
        transition: 'transform 0.15s ease',
        transform: expanded ? 'rotate(90deg)' : 'none',
        display: 'inline-flex',
        alignItems: 'center',
      }}
    >
      <ChevronRightIcon size={14} />
    </span>
  );

  const submenuContainerStyle: React.CSSProperties = {
    margin: '2px 6px 4px',
    padding: '4px 0 4px 8px',
    borderLeft: '2px solid var(--border-color)',
    backgroundColor: 'var(--bg-secondary)',
    borderRadius: '0 6px 6px 0',
  };

  const handleAppReload = async () => {
    setShowMenu(false);
    if (typeof window === 'undefined') {
      return;
    }
    try {
      if ('serviceWorker' in navigator) {
        const registration = await navigator.serviceWorker.getRegistration();
        if (registration) {
          await Promise.race([
            registration.update(),
            new Promise<void>((resolve) => setTimeout(resolve, 800)),
          ]);
        }
      }
    } catch {
      // Service Worker の更新確認に失敗してもページ再読み込みは続行する
    }
    window.location.reload();
  };

  const activeAccount = accounts.find((acc) => acc.id === activeAccountId) || accounts[0];
  const accountInitial =
    isLoggedIn && activeAccount?.username
      ? activeAccount.username.trim().charAt(0)
      : '';

  return (
    <div className={`${p}menu-wrapper`}>
      <button
        type="button"
        className={`${isMobile ? 'mobile-' : ''}hamburger-btn ${showMenu ? 'open' : ''}`}
        onClick={() => setShowMenu((prev) => !prev)}
        title={isLoggedIn && activeAccount?.username ? `${activeAccount.username}（メニュー）` : 'メニュー'}
        aria-label="アカウント・メニューを開閉"
        aria-expanded={showMenu}
      >
        {accountInitial ? (
          <span
            style={{
              fontWeight: 700,
              fontSize: isMobile ? '14px' : '15px',
              lineHeight: 1,
              display: 'inline-flex',
              alignItems: 'center',
              justifyContent: 'center',
            }}
          >
            {accountInitial}
          </span>
        ) : (
          <UserIcon size={isMobile ? 16 : 18} />
        )}
      </button>

      {showMenu && (
        <>
          <div
            className={`${p}menu-backdrop`}
            onClick={() => setShowMenu(false)}
            aria-hidden="true"
          />
          <div className={`${p}menu-dropdown`} role="menu" aria-label="メインメニュー">
            {/* アカウント切り替え（ログイン中のみ・最上部） */}
            <AccountMenuSection
              isLoggedIn={isLoggedIn}
              accounts={accounts}
              activeAccountId={activeAccountId}
              mode="switch"
              isMobile={isMobile}
              onSwitchAccount={(id) => {
                setShowMenu(false);
                onSwitchAccount(id);
              }}
            />

            {/* アカウント設定（ログイン中のみ） */}
            {isLoggedIn && (
              <>
                <button
                  type="button"
                  className={`${p}menu-item`}
                  role="menuitem"
                  aria-expanded={showAccountSettings}
                  onClick={() => setOpenSubmenu((prev) => (prev === 'account' ? null : 'account'))}
                  style={{ justifyContent: 'space-between' }}
                >
                  <span className={`${p}menu-item-left`}>
                    <AtSignIcon size={15} />
                    <span>アカウント設定</span>
                  </span>
                  {renderChevron(showAccountSettings)}
                </button>

                {showAccountSettings && (
                  <div style={submenuContainerStyle}>
                    <AccountMenuSection
                      isLoggedIn={isLoggedIn}
                      accounts={accounts}
                      activeAccountId={activeAccountId}
                      mode="manage"
                      isMobile={isMobile}
                      onRemoveAccount={(id) => {
                        setShowMenu(false);
                        onRemoveAccount(id);
                      }}
                      onOpenAddAccount={() => {
                        setShowMenu(false);
                        onOpenAddAccount();
                      }}
                    />
                  </div>
                )}
              </>
            )}

            {/* ログアウト（ログイン中のみ） */}
            {isLoggedIn && (
              <button
                type="button"
                className={`${p}menu-item danger`}
                role="menuitem"
                onClick={() => {
                  setShowMenu(false);
                  onLogout();
                }}
              >
                <span className={`${p}menu-item-left`}>
                  <LogOutIcon size={15} />
                  <span>ログアウト</span>
                </span>
              </button>
            )}

            {isLoggedIn && <div className={`${p}menu-divider`} />}

            {/* 更新（ログイン中のみ） */}
            {isLoggedIn && (
              <>
                <button
                  type="button"
                  className={`${p}menu-item`}
                  role="menuitem"
                  onClick={() => {
                    setShowMenu(false);
                    onRefresh(false);
                  }}
                >
                  <span className={`${p}menu-item-left`}>
                    <RefreshIcon size={15} />
                    <span>更新</span>
                  </span>
                </button>
                <button
                  type="button"
                  className={`${p}menu-item`}
                  role="menuitem"
                  onClick={() => {
                    setShowMenu(false);
                    onRefresh(true);
                  }}
                >
                  <span className={`${p}menu-item-left`}>
                    <RefreshClearIcon size={15} />
                    <span>キャッシュクリアして更新</span>
                  </span>
                </button>
              </>
            )}

            {isLoggedIn && <div className={`${p}menu-divider`} />}

            {/* 表示設定 */}
            <button
              type="button"
              className={`${p}menu-item`}
              role="menuitem"
              aria-expanded={showDisplaySettings}
              onClick={() => setOpenSubmenu((prev) => (prev === 'display' ? null : 'display'))}
              style={{ justifyContent: 'space-between' }}
            >
              <span className={`${p}menu-item-left`}>
                <SlidersIcon size={15} />
                <span>表示設定</span>
              </span>
              {renderChevron(showDisplaySettings)}
            </button>

            {showDisplaySettings && (
              <div style={submenuContainerStyle}>
                {!isMobile && onChangeLayoutMode && (
                  <div className="menu-section">
                    <span className="menu-section-label">
                      <span>レイアウト</span>
                    </span>
                    <div className="menu-segment-group" role="group" aria-label="画面レイアウト切替">
                      <button
                        type="button"
                        className={`menu-segment-btn ${layoutMode === 'horizontal' ? 'active' : ''}`}
                        onClick={() => {
                          onChangeLayoutMode('horizontal');
                          setShowMenu(false);
                        }}
                        title="左右ペイン分割"
                        aria-label="左右ペイン分割"
                        style={{ padding: '4px 10px', fontSize: '15px' }}
                      >
                        ◫
                      </button>
                      <button
                        type="button"
                        className={`menu-segment-btn ${layoutMode === 'vertical' ? 'active' : ''}`}
                        onClick={() => {
                          onChangeLayoutMode('vertical');
                          setShowMenu(false);
                        }}
                        title="上下ペイン分割"
                        aria-label="上下ペイン分割"
                        style={{ padding: '4px 10px', fontSize: '15px' }}
                      >
                        ⬒
                      </button>
                      <button
                        type="button"
                        className={`menu-segment-btn ${layoutMode === 'single' ? 'active' : ''}`}
                        onClick={() => {
                          onChangeLayoutMode('single');
                          setShowMenu(false);
                        }}
                        title="画面切替（単一画面）"
                        aria-label="画面切替（単一画面）"
                        style={{ padding: '4px 10px', fontSize: '15px' }}
                      >
                        ▢
                      </button>
                    </div>
                  </div>
                )}

                <div className={`${p}menu-section`}>
                  <span className={`${p}menu-section-label`}>
                    <span>文字サイズ</span>
                  </span>
                  <div className={`${p}menu-segment-group`} role="group" aria-label="文字サイズ切替">
                    {(['small', 'medium', 'large'] as const).map((sz) => {
                      const label = sz === 'small' ? '小' : sz === 'medium' ? '中' : '大';
                      const title =
                        sz === 'small'
                          ? '文字サイズ: 小'
                          : sz === 'medium'
                            ? '文字サイズ: 中（標準）'
                            : '文字サイズ: 大';
                      return (
                        <button
                          key={sz}
                          type="button"
                          className={`${p}menu-segment-btn ${fontSize === sz ? 'active' : ''}`}
                          onClick={() => {
                            setFontSize(sz);
                            setShowMenu(false);
                          }}
                          title={title}
                        >
                          {label}
                        </button>
                      );
                    })}
                  </div>
                </div>

                <div className={`${p}menu-section`}>
                  <span className={`${p}menu-section-label`}>
                    <span>テーマ</span>
                  </span>
                  <div
                    role="group"
                    aria-label="テーマ切替"
                    style={{ display: 'flex', alignItems: 'center', gap: '8px' }}
                  >
                    {(
                      [
                        { id: 'light-blue', color: '#3b82f6', title: 'ライト（ブルー系）' },
                        { id: 'light-orange', color: '#f97316', title: 'ライト（オレンジ系）' },
                        { id: 'light-gray', color: '#9ca3af', title: 'ライト（グレー系）' },
                        { id: 'dark', color: '#0f172a', title: 'ダークテーマ' },
                      ] as const
                    ).map((opt) => {
                      const isActive = theme === opt.id;
                      return (
                        <button
                          key={opt.id}
                          type="button"
                          onClick={() => {
                            setTheme(opt.id);
                            setShowMenu(false);
                          }}
                          title={opt.title}
                          aria-label={opt.title}
                          aria-pressed={isActive}
                          style={{
                            width: '22px',
                            height: '22px',
                            borderRadius: '50%',
                            backgroundColor: opt.color,
                            border: isActive ? '2px solid var(--text-primary)' : '1px solid var(--border-color)',
                            outline: isActive ? '2px solid var(--accent-color)' : 'none',
                            outlineOffset: '1px',
                            cursor: 'pointer',
                            padding: 0,
                            flexShrink: 0,
                          }}
                        />
                      );
                    })}
                  </div>
                </div>

                {!isMobile && onToggleDesktopNotification && (
                  <button
                    type="button"
                    className="menu-item"
                    role="menuitemcheckbox"
                    aria-checked={desktopNotificationEnabled}
                    onClick={() => {
                      onToggleDesktopNotification();
                    }}
                    style={{ justifyContent: 'space-between' }}
                    title="タブが非表示のときに新着メールをデスクトップ通知でお知らせします"
                  >
                    <span className="menu-item-left">
                      <svg
                        viewBox="0 0 24 24"
                        width="15"
                        height="15"
                        fill="none"
                        stroke="currentColor"
                        strokeWidth="2"
                        strokeLinecap="round"
                        strokeLinejoin="round"
                        style={{ flexShrink: 0 }}
                      >
                        <path d="M18 8A6 6 0 0 0 6 8c0 7-3 9-3 9h18s-3-2-3-9" />
                        <path d="M13.73 21a2 2 0 0 1-3.46 0" />
                      </svg>
                      <span>デスクトップ通知</span>
                    </span>
                    <span
                      style={{
                        fontSize: '0.72rem',
                        fontWeight: 700,
                        padding: '1px 7px',
                        borderRadius: '999px',
                        backgroundColor: desktopNotificationEnabled
                          ? 'var(--accent-color, #2563eb)'
                          : 'var(--bg-subtle)',
                        color: desktopNotificationEnabled ? '#ffffff' : 'var(--text-muted)',
                        border: desktopNotificationEnabled ? 'none' : '1px solid var(--border-color)',
                        flexShrink: 0,
                      }}
                    >
                      {desktopNotificationEnabled ? 'ON' : 'OFF'}
                    </span>
                  </button>
                )}

                <a
                  href={switchViewHref}
                  className={`${p}menu-item`}
                  role="menuitem"
                  onClick={() => {
                    onSwitchView();
                    setShowMenu(false);
                  }}
                >
                  <span className={`${p}menu-item-left`}>
                    {isMobile ? <MonitorIcon size={15} /> : <SmartphoneIcon size={15} />}
                    <span>{isMobile ? 'PC版へ切り替え' : 'スマホ版へ切り替え'}</span>
                  </span>
                </a>
              </div>
            )}

            {/* ログイン履歴（ログイン中のみ） */}
            {isLoggedIn && (
              <>
                <div className={`${p}menu-divider`} />
                <button
                  type="button"
                  className={`${p}menu-item`}
                  role="menuitem"
                  onClick={() => {
                    setShowMenu(false);
                    setShowLoginHistoryModal(true);
                  }}
                >
                  <span className={`${p}menu-item-left`}>
                    <svg
                      viewBox="0 0 24 24"
                      width="15"
                      height="15"
                      fill="none"
                      stroke="currentColor"
                      strokeWidth="2"
                      strokeLinecap="round"
                      strokeLinejoin="round"
                      style={{ flexShrink: 0 }}
                    >
                      <circle cx="12" cy="12" r="10" />
                      <polyline points="12 6 12 12 16 14" />
                    </svg>
                    <span>ログイン履歴</span>
                  </span>
                </button>
              </>
            )}

            {!isLoggedIn && <div className={`${p}menu-divider`} />}

            {/* 通信ログ */}
            {onOpenNetworkLog && (
              <button
                type="button"
                className={`${p}menu-item`}
                role="menuitem"
                onClick={() => {
                  setShowMenu(false);
                  onOpenNetworkLog();
                }}
              >
                <span className={`${p}menu-item-left`}>
                  <svg
                    viewBox="0 0 24 24"
                    width="15"
                    height="15"
                    fill="none"
                    stroke="currentColor"
                    strokeWidth="2"
                    strokeLinecap="round"
                    strokeLinejoin="round"
                    style={{ flexShrink: 0 }}
                  >
                    <polyline points="22 12 18 12 15 21 9 3 6 12 2 12" />
                  </svg>
                  <span>通信ログ</span>
                </span>
              </button>
            )}

            {/* アプリを再読み込み（PWA等のstandalone環境向け） */}
            <button
              type="button"
              className={`${p}menu-item`}
              role="menuitem"
              onClick={handleAppReload}
            >
              <span className={`${p}menu-item-left`}>
                <RefreshIcon size={15} />
                <span>アプリを再読み込み</span>
              </span>
            </button>

            {/* IMAPメールについて */}
            <button
              type="button"
              className={`${p}menu-item`}
              role="menuitem"
              onClick={() => {
                setShowMenu(false);
                setShowAboutModal(true);
              }}
            >
              <span className={`${p}menu-item-left`}>
                <svg
                  viewBox="0 0 24 24"
                  width="15"
                  height="15"
                  fill="none"
                  stroke="currentColor"
                  strokeWidth="2"
                  strokeLinecap="round"
                  strokeLinejoin="round"
                  style={{ flexShrink: 0 }}
                >
                  <circle cx="12" cy="12" r="10" />
                  <line x1="12" y1="16" x2="12" y2="12" />
                  <line x1="12" y1="8" x2="12.01" y2="8" />
                </svg>
                <span>IMAPメールについて</span>
              </span>
            </button>
          </div>
        </>
      )}

      <AboutModal
        isOpen={showAboutModal}
        onClose={() => setShowAboutModal(false)}
      />
      <LoginHistoryModal
        isOpen={showLoginHistoryModal}
        onClose={() => setShowLoginHistoryModal(false)}
        activeAccountId={activeAccountId}
      />
    </div>
  );
}
