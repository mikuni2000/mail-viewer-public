'use client';

import React from 'react';
import { AccountSession } from '../../types/mail';
import { CheckIcon, PlusIcon, SwitchAccountIcon, TrashIcon } from '../common/MailIcons';

export interface AccountMenuSectionProps {
  isLoggedIn: boolean;
  accounts: AccountSession[];
  activeAccountId: string;
  mode: 'switch' | 'manage';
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
            <button
              key={acc.id}
              type="button"
              className={menuItemClass}
              role="menuitem"
              disabled={isActive}
              onClick={() => {
                if (!isActive) {
                  onSwitchAccount?.(acc.id);
                }
              }}
              title={isActive ? acc.username : `${acc.username} に切り替え`}
              style={{
                fontWeight: isActive ? 700 : undefined,
                cursor: isActive ? 'default' : undefined,
                backgroundColor: isActive ? 'var(--bg-active)' : undefined,
              }}
            >
              <span
                className={menuItemLeftClass}
                style={{ minWidth: 0, flex: 1, overflow: 'hidden', gap: '10px' }}
              >
                {isActive ? (
                  <CheckIcon size={15} style={{ color: 'var(--accent-color, #2563eb)' }} />
                ) : (
                  <SwitchAccountIcon size={15} />
                )}
                <span
                  style={{
                    minWidth: 0,
                    overflow: 'hidden',
                    textOverflow: 'ellipsis',
                    whiteSpace: 'nowrap',
                  }}
                >
                  {acc.username}
                </span>
              </span>
            </button>
          );
        })}
      </>
    );
  }

  const canRemove = accounts.length > 1;
  return (
    <>
      <button
        type="button"
        className={menuItemClass}
        role="menuitem"
        onClick={() => onOpenAddAccount?.()}
        title="アカウント・サーバーを追加"
      >
        <span className={menuItemLeftClass}>
          <PlusIcon size={15} />
          <span>アカウントを追加</span>
        </span>
      </button>
      {orderedAccounts.map((acc) => (
        <button
          key={`remove-${acc.id}`}
          type="button"
          className={`${menuItemClass} danger`}
          role="menuitem"
          disabled={!canRemove}
          onClick={() => {
            if (canRemove) {
              onRemoveAccount?.(acc.id);
            }
          }}
          title={
            canRemove
              ? `${acc.username} を削除`
              : '最後のアカウントは削除できません（ログアウトをご利用ください）'
          }
          style={{
            opacity: !canRemove ? 0.45 : undefined,
            cursor: !canRemove ? 'not-allowed' : undefined,
            backgroundColor: !canRemove ? 'transparent' : undefined,
          }}
        >
          <span
            className={menuItemLeftClass}
            style={{ minWidth: 0, flex: 1, overflow: 'hidden', gap: '10px' }}
          >
            <TrashIcon size={15} />
            <span
              style={{
                minWidth: 0,
                overflow: 'hidden',
                textOverflow: 'ellipsis',
                whiteSpace: 'nowrap',
              }}
            >
              {acc.username}
            </span>
            <span style={{ flexShrink: 0, whiteSpace: 'nowrap' }}>を削除</span>
          </span>
        </button>
      ))}
    </>
  );
}
