import React from 'react';
import { Menu } from '@base-ui/react/menu';
import { AccountSession, FolderInfo, QuotaInfo } from '../../types/mail';
import { CheckIcon, PlusIcon, SwitchAccountIcon, TrashIcon } from '../common/MailIcons';
import { AccountUsage } from './AccountUsage';
import styles from './AccountMenuSection.module.css';

export interface AccountMenuSectionProps {
  isLoggedIn: boolean;
  accounts: AccountSession[];
  activeAccountId: string;
  mode: 'switch' | 'manage';
  /** 選択中のアカウントの容量と総メール数。どのアカウントのものか分かるよう、同じ枠の中に出す */
  quota?: QuotaInfo | null;
  folders?: FolderInfo[];
  isMobile?: boolean;
  onSwitchAccount?: (accountId: string) => void;
  onRemoveAccount?: (accountId: string) => void;
  onOpenAddAccount?: () => void;
}

/**
 * ハンバーガーメニュー内のアカウント切り替え・追加・削除セクション
 */
export function AccountMenuSection({
  isLoggedIn,
  accounts,
  activeAccountId,
  mode,
  quota = null,
  folders = [],
  isMobile = false,
  onSwitchAccount,
  onRemoveAccount,
  onOpenAddAccount,
}: AccountMenuSectionProps) {
  if (!isLoggedIn || !accounts || accounts.length === 0) {
    return null;
  }

  const orderedAccounts = [
    ...accounts.filter((acc) => acc.id === activeAccountId),
    ...accounts.filter((acc) => acc.id !== activeAccountId),
  ];

  const menuItemClass = isMobile ? 'mobile-menu-item' : 'menu-item';
  const menuItemLeftClass = isMobile ? 'mobile-menu-item-left' : 'menu-item-left';

  if (mode === 'switch') {
    return (
      <>
        {orderedAccounts.map((acc) => {
          const isActive = acc.id === activeAccountId;
          return (
            <Menu.Item
              key={acc.id}
              className={`${menuItemClass} ${styles.switchItem}`}
              disabled={isActive}
              onClick={() => onSwitchAccount?.(acc.id)}
              title={isActive ? acc.username : `${acc.username} に切り替え`}
            >
              <span className={`${menuItemLeftClass} ${styles.itemLeft}`}>
                {isActive ? (
                  <CheckIcon size={15} className={styles.activeIcon} />
                ) : (
                  <SwitchAccountIcon size={15} />
                )}
                <span className={styles.accountText}>
                  <span className={styles.username}>{acc.username}</span>
                  {isActive && <AccountUsage quota={quota} folders={folders} />}
                </span>
              </span>
            </Menu.Item>
          );
        })}
      </>
    );
  }

  const canRemove = accounts.length > 1;
  return (
    <>
      <Menu.Item
        className={menuItemClass}
        onClick={() => onOpenAddAccount?.()}
        title="アカウント・サーバーを追加"
      >
        <span className={menuItemLeftClass}>
          <PlusIcon size={15} />
          <span>アカウントを追加</span>
        </span>
      </Menu.Item>
      {orderedAccounts.map((acc) => (
        <Menu.Item
          key={`remove-${acc.id}`}
          className={`${menuItemClass} danger ${styles.removeItem}`}
          disabled={!canRemove}
          onClick={() => onRemoveAccount?.(acc.id)}
          title={
            canRemove
              ? `${acc.username} を削除`
              : '最後のアカウントは削除できません（ログアウトをご利用ください）'
          }
        >
          <span className={`${menuItemLeftClass} ${styles.itemLeft}`}>
            <TrashIcon size={15} />
            <span className={styles.username}>
              {acc.username}
            </span>
            <span className={styles.removeLabel}>を削除</span>
          </span>
        </Menu.Item>
      ))}
    </>
  );
}
