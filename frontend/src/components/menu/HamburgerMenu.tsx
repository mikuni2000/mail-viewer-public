import React, { useEffect, useState } from 'react';
import { Menu as BaseMenu } from '@base-ui/react/menu';
import { AccountSession, FolderInfo, QuotaInfo } from '../../types/mail';
import { FontSize, LayoutMode, ThemeMode } from '../../hooks/useAppearance';
import { AccountMenuSection } from './AccountMenuSection';
import { AboutModal } from '../modals/AboutModal';
import { LoginHistoryModal } from '../modals/LoginHistoryModal';
import { Menu, MenuSegmentGroup } from '../common/Menu';
import {
  AtSignIcon,
  BellIcon,
  ChevronRightIcon,
  DispatchIcon,
  LogOutIcon,
  MonitorIcon,
  RefreshClearIcon,
  RefreshIcon,
  SlidersIcon,
  SmartphoneIcon,
  UserIcon,
} from '../common/MailIcons';
import styles from './HamburgerMenu.module.css';

const LAYOUT_OPTIONS = [
  { value: 'horizontal', label: '◫', title: '左右ペイン分割' },
  { value: 'vertical', label: '⬒', title: '上下ペイン分割' },
  { value: 'single', label: '▢', title: '画面切替（単一画面）' },
] as const;

const FONT_SIZE_OPTIONS = [
  { value: 'small', label: '小', title: '文字サイズ: 小' },
  { value: 'medium', label: '中', title: '文字サイズ: 中（標準）' },
  { value: 'large', label: '大', title: '文字サイズ: 大' },
] as const;

const THEME_OPTIONS = [
  { id: 'light-blue', color: '#3b82f6', title: 'ライト（ブルー系）' },
  { id: 'light-orange', color: '#f97316', title: 'ライト（オレンジ系）' },
  { id: 'light-gray', color: '#9ca3af', title: 'ライト（グレー系）' },
  { id: 'dark', color: '#0f172a', title: 'ダークテーマ' },
] as const;

export interface HamburgerMenuProps {
  variant: 'pc' | 'mobile';
  isLoggedIn: boolean;
  currentFolder: string;
  viewMode: string;
  accounts: AccountSession[];
  activeAccountId: string;
  quota: QuotaInfo | null;
  folders: FolderInfo[];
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
  onOpenSortRules: () => void;
  onOpenNetworkLog?: () => void;
  desktopNotificationEnabled?: boolean;
  onToggleDesktopNotification?: () => void;
  onSwitchView: () => void;
  switchViewHref: string;
  onLogout: () => void;
}

function isStandalonePwa(): boolean {
  if (typeof window === 'undefined') {
    return false;
  }
  const nav = navigator as Navigator & { standalone?: boolean };
  return (
    nav.standalone === true ||
    (typeof window.matchMedia === 'function' &&
      window.matchMedia('(display-mode: standalone)').matches)
  );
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
  quota,
  folders,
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
  onOpenSortRules,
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
  const [isStandalone, setIsStandalone] = useState(isStandalonePwa);
  const showDisplaySettings = openSubmenu === 'display';
  const showAccountSettings = openSubmenu === 'account';

  const isMobile = variant === 'mobile';
  const p = isMobile ? 'mobile-' : '';

  useEffect(() => {
    if (typeof window === 'undefined' || typeof window.matchMedia !== 'function') {
      return;
    }
    const mq = window.matchMedia('(display-mode: standalone)');
    const handleChange = () => setIsStandalone(isStandalonePwa());
    handleChange();
    mq.addEventListener('change', handleChange);
    return () => mq.removeEventListener('change', handleChange);
  }, []);

  useEffect(() => {
    if (!showMenu) {
      setOpenSubmenu(null);
    }
  }, [showMenu]);

  const resetTriggerViewMode = isMobile ? viewMode : '';
  useEffect(() => {
    setShowMenu(false);
  }, [currentFolder, isLoggedIn, resetTriggerViewMode]);

  const chevron = (
    <span className={styles.chevron}>
      <ChevronRightIcon size={14} />
    </span>
  );

  const handleAppReload = async () => {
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
      <Menu
        isOpen={showMenu}
        onOpenChange={setShowMenu}
        align="end"
        sideOffset={6}
        hasBackdrop
        backdropClassName={styles.backdrop}
        className={`${p}menu-dropdown`}
        ariaLabel="メインメニュー"
        trigger={
          <button
            type="button"
            className={`${p}hamburger-btn ${showMenu ? 'open' : ''}`}
            title={isLoggedIn && activeAccount?.username ? `${activeAccount.username}（メニュー）` : 'メニュー'}
            aria-label="アカウント・メニューを開閉"
          >
            {accountInitial ? (
              <span>{accountInitial}</span>
            ) : (
              <UserIcon size={isMobile ? 16 : 18} />
            )}
          </button>
        }
      >
        {/* アカウント切り替え（ログイン中のみ・最上部） */}
        <AccountMenuSection
          isLoggedIn={isLoggedIn}
          accounts={accounts}
          activeAccountId={activeAccountId}
          mode="switch"
          quota={quota}
          folders={folders}
          isMobile={isMobile}
          onSwitchAccount={onSwitchAccount}
        />

        {/* アカウント設定（ログイン中のみ） */}
        {isLoggedIn && (
          <>
            <BaseMenu.Item
              className={`${p}menu-item`}
              closeOnClick={false}
              aria-expanded={showAccountSettings}
              onClick={() => setOpenSubmenu((prev) => (prev === 'account' ? null : 'account'))}
            >
              <span className={`${p}menu-item-left`}>
                <AtSignIcon size={15} />
                <span>アカウント設定</span>
              </span>
              {chevron}
            </BaseMenu.Item>

            {showAccountSettings && (
              <div className={styles.submenu}>
                <AccountMenuSection
                  isLoggedIn={isLoggedIn}
                  accounts={accounts}
                  activeAccountId={activeAccountId}
                  mode="manage"
                  isMobile={isMobile}
                  onRemoveAccount={onRemoveAccount}
                  onOpenAddAccount={onOpenAddAccount}
                />
              </div>
            )}
          </>
        )}

        {/* ログアウト（ログイン中のみ） */}
        {isLoggedIn && (
          <BaseMenu.Item
            className={`${p}menu-item danger`}
            onClick={onLogout}
          >
            <span className={`${p}menu-item-left`}>
              <LogOutIcon size={15} />
              <span>ログアウト</span>
            </span>
          </BaseMenu.Item>
        )}

        {isLoggedIn && <div className={`${p}menu-divider`} />}

        {/* 更新（ログイン中のみ） */}
        {isLoggedIn && (
          <>
            <BaseMenu.Item
              className={`${p}menu-item`}
              onClick={() => onRefresh(false)}
            >
              <span className={`${p}menu-item-left`}>
                <RefreshIcon size={15} />
                <span>更新</span>
              </span>
            </BaseMenu.Item>
            <BaseMenu.Item
              className={`${p}menu-item`}
              onClick={() => onRefresh(true)}
            >
              <span className={`${p}menu-item-left`}>
                <RefreshClearIcon size={15} />
                <span>キャッシュクリアして更新</span>
              </span>
            </BaseMenu.Item>
          </>
        )}

        {/* アプリを再読み込み（PWA等のstandalone環境向け） */}
        {isStandalone && (
          <BaseMenu.Item
            className={`${p}menu-item`}
            onClick={handleAppReload}
          >
            <span className={`${p}menu-item-left`}>
              <RefreshIcon size={15} />
              <span>アプリを再読み込み</span>
            </span>
          </BaseMenu.Item>
        )}

        {(isLoggedIn || isStandalone) && <div className={`${p}menu-divider`} />}

        {/* 表示設定 */}
        <BaseMenu.Item
          className={`${p}menu-item`}
          closeOnClick={false}
          aria-expanded={showDisplaySettings}
          onClick={() => setOpenSubmenu((prev) => (prev === 'display' ? null : 'display'))}
        >
          <span className={`${p}menu-item-left`}>
            <SlidersIcon size={15} />
            <span>表示設定</span>
          </span>
          {chevron}
        </BaseMenu.Item>

        {showDisplaySettings && (
          <div className={styles.submenu}>
            {!isMobile && onChangeLayoutMode && (
              <MenuSegmentGroup
                label="レイアウト"
                ariaLabel="画面レイアウト切替"
                value={layoutMode}
                options={LAYOUT_OPTIONS}
                onChange={onChangeLayoutMode}
                buttonClassName={styles.layoutButton}
              />
            )}

            <MenuSegmentGroup
              label="文字サイズ"
              ariaLabel="文字サイズ切替"
              value={fontSize}
              options={FONT_SIZE_OPTIONS}
              onChange={setFontSize}
              isMobile={isMobile}
            />

            <div className={`${p}menu-section`}>
              <span className={`${p}menu-section-label`}>
                <span>テーマ</span>
              </span>
              <BaseMenu.RadioGroup
                aria-label="テーマ切替"
                className={styles.themeSwatches}
                value={theme}
                onValueChange={setTheme}
              >
                {THEME_OPTIONS.map((opt) => (
                  <BaseMenu.RadioItem
                    key={opt.id}
                    value={opt.id}
                    closeOnClick
                    title={opt.title}
                    aria-label={opt.title}
                    className={styles.themeSwatch}
                    style={{ backgroundColor: opt.color }}
                  />
                ))}
              </BaseMenu.RadioGroup>
            </div>

            {!isMobile && onToggleDesktopNotification && (
              <BaseMenu.CheckboxItem
                className="menu-item"
                checked={desktopNotificationEnabled}
                onCheckedChange={onToggleDesktopNotification}
                title="タブが非表示のときに新着メールをデスクトップ通知でお知らせします"
              >
                <span className="menu-item-left">
                  <BellIcon size={15} className={styles.icon} />
                  <span>デスクトップ通知</span>
                </span>
                <span className={styles.toggleState}>
                  {desktopNotificationEnabled ? 'ON' : 'OFF'}
                </span>
              </BaseMenu.CheckboxItem>
            )}

            <BaseMenu.LinkItem
              closeOnClick
              href={switchViewHref}
              className={`${p}menu-item`}
              onClick={onSwitchView}
            >
              <span className={`${p}menu-item-left`}>
                {isMobile ? <MonitorIcon size={15} /> : <SmartphoneIcon size={15} />}
                <span>{isMobile ? 'PC版へ切り替え' : 'スマホ版へ切り替え'}</span>
              </span>
            </BaseMenu.LinkItem>
          </div>
        )}

        {/* 振り分け設定（ログイン中のみ） */}
        {isLoggedIn && (
          <BaseMenu.Item className={`${p}menu-item`} onClick={onOpenSortRules}>
            <span className={`${p}menu-item-left`}>
              <DispatchIcon size={15} />
              <span>振り分け設定</span>
            </span>
          </BaseMenu.Item>
        )}

        <div className={`${p}menu-divider`} />

        {/* ログイン履歴（ログイン中のみ） */}
        {isLoggedIn && (
          <BaseMenu.Item
            className={`${p}menu-item`}
            onClick={() => setShowLoginHistoryModal(true)}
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
                className={styles.icon}
              >
                <circle cx="12" cy="12" r="10" />
                <polyline points="12 6 12 12 16 14" />
              </svg>
              <span>ログイン履歴</span>
            </span>
          </BaseMenu.Item>
        )}

        {/* 通信ログ */}
        {onOpenNetworkLog && (
          <BaseMenu.Item
            className={`${p}menu-item`}
            onClick={onOpenNetworkLog}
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
                className={styles.icon}
              >
                <polyline points="22 12 18 12 15 21 9 3 6 12 2 12" />
              </svg>
              <span>通信ログ</span>
            </span>
          </BaseMenu.Item>
        )}

        {/* アプリケーション情報 */}
        <BaseMenu.Item
          className={`${p}menu-item`}
          onClick={() => setShowAboutModal(true)}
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
              className={styles.icon}
            >
              <circle cx="12" cy="12" r="10" />
              <line x1="12" y1="16" x2="12" y2="12" />
              <line x1="12" y1="8" x2="12.01" y2="8" />
            </svg>
            <span>アプリケーション情報</span>
          </span>
        </BaseMenu.Item>
      </Menu>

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
