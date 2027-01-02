import React, { useEffect, useRef } from 'react';
import { Menu as BaseMenu } from '@base-ui/react/menu';
import styles from './Menu.module.css';

export interface MenuProps {
  isOpen: boolean;
  onOpenChange: (open: boolean) => void;
  /** メニューを開くボタン（<button> 要素） */
  trigger?: React.ReactElement;
  /** ボタンがない場合の表示位置（画面上の座標） */
  position?: { x: number; y: number } | null;
  align?: 'start' | 'end';
  side?: 'top' | 'bottom';
  sideOffset?: number;
  /** 指定すると背面を覆い、メニュー外の操作を受け付けない */
  hasBackdrop?: boolean;
  backdropClassName?: string;
  className?: string;
  ariaLabel?: string;
  children: React.ReactNode;
}

/**
 * 共通メニューベースコンポーネント。
 * 矢印キーでの選択、外側クリック・Escape で閉じる処理、画面内に収める配置は Base UI の Menu に任せる。
 */
export function Menu({
  isOpen,
  onOpenChange,
  trigger,
  position,
  align = 'start',
  side = 'bottom',
  sideOffset = 4,
  hasBackdrop = false,
  backdropClassName,
  className = 'action-menu-dropdown',
  ariaLabel,
  children,
}: MenuProps) {
  const onOpenChangeRef = useRef(onOpenChange);
  onOpenChangeRef.current = onOpenChange;

  // 本文の iframe 内のクリックは親画面に届かないため、フォーカスが移ったことを見て閉じる
  useEffect(() => {
    if (!isOpen) return;
    const handleWindowBlur = () => onOpenChangeRef.current(false);
    window.addEventListener('blur', handleWindowBlur);
    return () => window.removeEventListener('blur', handleWindowBlur);
  }, [isOpen]);

  const anchor = position
    ? { getBoundingClientRect: () => new DOMRect(position.x, position.y, 0, 0) }
    : undefined;

  return (
    <BaseMenu.Root open={isOpen} onOpenChange={onOpenChange} modal={false}>
      {trigger && <BaseMenu.Trigger render={trigger} />}
      <BaseMenu.Portal>
        {hasBackdrop && (
          <BaseMenu.Backdrop
            className={backdropClassName ? `${styles.backdrop} ${backdropClassName}` : styles.backdrop}
          />
        )}
        <BaseMenu.Positioner
          className={styles.positioner}
          anchor={anchor}
          align={align}
          side={side}
          sideOffset={sideOffset}
          collisionPadding={8}
        >
          <BaseMenu.Popup
            className={className}
            aria-label={ariaLabel}
            // マウスやタッチで閉じたときはボタンに戻さない（続けて ↓ キーでメールを選べるように）
            finalFocus={(closeType) => closeType === 'keyboard'}
            onContextMenu={(e) => e.preventDefault()}
          >
            {children}
          </BaseMenu.Popup>
        </BaseMenu.Positioner>
      </BaseMenu.Portal>
    </BaseMenu.Root>
  );
}

export interface MenuSegmentGroupProps<T extends string> {
  label: string;
  ariaLabel: string;
  value: T | undefined;
  options: ReadonlyArray<{ value: T; label: string; title: string }>;
  onChange: (value: T) => void;
  isMobile?: boolean;
  className?: string;
  buttonClassName?: string;
}

/**
 * メニュー内に横並びで置く択一ボタン（文字サイズ・表示形式など）。選ぶとメニューを閉じる。
 */
export function MenuSegmentGroup<T extends string>({
  label,
  ariaLabel,
  value,
  options,
  onChange,
  isMobile = false,
  className = '',
  buttonClassName = '',
}: MenuSegmentGroupProps<T>) {
  const p = isMobile ? 'mobile-' : '';
  return (
    <div className={`${p}menu-section ${className}`}>
      <span className={`${p}menu-section-label`}>
        <span>{label}</span>
      </span>
      <BaseMenu.RadioGroup
        className={`${p}menu-segment-group`}
        aria-label={ariaLabel}
        value={value}
        onValueChange={onChange}
      >
        {options.map((option) => (
          <BaseMenu.RadioItem
            key={option.value}
            value={option.value}
            closeOnClick
            className={`${p}menu-segment-btn ${value === option.value ? 'active' : ''} ${buttonClassName}`}
            title={option.title}
            aria-label={option.title}
          >
            {option.label}
          </BaseMenu.RadioItem>
        ))}
      </BaseMenu.RadioGroup>
    </div>
  );
}
