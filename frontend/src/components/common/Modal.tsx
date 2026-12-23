'use client';

import React, { useEffect, useRef } from 'react';

/**
 * モーダルオーバーレイ内でのホイールイベントが背後のメイン画面へ伝播するのを防ぐフック。
 * モーダル内のスクロール可能要素が進行方向にまだスクロールできる場合のみ通過させ、
 * 端に到達している場合やスクロール可能要素がない場合は preventDefault() で遮断する。
 */
export function useModalWheelLock(
  ref: React.RefObject<HTMLElement | null>,
  active: boolean
): void {
  useEffect(() => {
    const root = ref.current;
    if (!active || !root) return;

    const handleWheel = (e: WheelEvent) => {
      if (e.ctrlKey) return;

      const deltaY = e.deltaY;
      const deltaX = e.deltaX;
      let node = e.target instanceof Element ? e.target : null;

      while (node && node !== root) {
        const style = window.getComputedStyle(node);
        const canScrollY =
          (style.overflowY === 'auto' ||
            style.overflowY === 'scroll' ||
            node.tagName === 'TEXTAREA') &&
          node.scrollHeight > node.clientHeight + 1;

        if (canScrollY && deltaY !== 0) {
          const atTop = node.scrollTop <= 0;
          const atBottom = node.scrollTop + node.clientHeight >= node.scrollHeight - 1;
          if ((deltaY < 0 && !atTop) || (deltaY > 0 && !atBottom)) {
            return;
          }
        }

        const canScrollX =
          (style.overflowX === 'auto' || style.overflowX === 'scroll') &&
          node.scrollWidth > node.clientWidth + 1;

        if (canScrollX && deltaX !== 0) {
          const atLeft = node.scrollLeft <= 0;
          const atRight = node.scrollLeft + node.clientWidth >= node.scrollWidth - 1;
          if ((deltaX < 0 && !atLeft) || (deltaX > 0 && !atRight)) {
            return;
          }
        }

        node = node.parentElement;
      }

      e.preventDefault();
    };

    root.addEventListener('wheel', handleWheel, { passive: false });
    return () => {
      root.removeEventListener('wheel', handleWheel);
    };
  }, [ref, active]);
}

export interface ModalProps {
  isOpen: boolean;
  onClose: () => void;
  /** Escape キー押下時のカスタムハンドラ（未指定時は onClose を呼ぶ） */
  onEscape?: () => void;
  /** Escape キーで閉じる処理を有効にするか（デフォルト: true） */
  closeOnEscape?: boolean;
  ariaLabelledBy?: string;
  ariaLabel?: string;
  zIndex?: number;
  backdropStyle?: React.CSSProperties;
  maxWidth?: string;
  dialogStyle?: React.CSSProperties;
  backdropClassName?: string;
  dialogClassName?: string;
  children: React.ReactNode;
}

/**
 * 共通モーダルベースコンポーネント。
 * 表示ガード・Escapeキー処理・背景オーバーレイ・ダイアログ枠（ARIA属性含む）を共通化する。
 */
export function Modal({
  isOpen,
  onClose,
  onEscape,
  closeOnEscape = true,
  ariaLabelledBy,
  ariaLabel,
  zIndex,
  backdropStyle,
  maxWidth,
  dialogStyle,
  backdropClassName,
  dialogClassName,
  children,
}: ModalProps) {
  const backdropRef = useRef<HTMLDivElement>(null);
  useModalWheelLock(backdropRef, isOpen);

  useEffect(() => {
    if (!isOpen || !closeOnEscape) return;
    const handleKeyDown = (e: KeyboardEvent) => {
      if (e.key === 'Escape') {
        e.stopPropagation();
        if (onEscape) {
          onEscape();
        } else {
          onClose();
        }
      }
    };
    window.addEventListener('keydown', handleKeyDown);
    return () => window.removeEventListener('keydown', handleKeyDown);
  }, [isOpen, closeOnEscape, onEscape, onClose]);

  if (!isOpen) return null;

  const mergedBackdropStyle: React.CSSProperties | undefined =
    zIndex !== undefined || backdropStyle
      ? { ...(zIndex !== undefined ? { zIndex } : {}), ...backdropStyle }
      : undefined;

  const mergedDialogStyle: React.CSSProperties | undefined =
    maxWidth !== undefined || dialogStyle
      ? { ...(maxWidth !== undefined ? { maxWidth } : {}), ...dialogStyle }
      : undefined;

  return (
    <div
      ref={backdropRef}
      className={backdropClassName ? `modal-backdrop ${backdropClassName}` : 'modal-backdrop'}
      style={mergedBackdropStyle}
    >
      <div
        className={dialogClassName ? `modal-dialog ${dialogClassName}` : 'modal-dialog'}
        style={mergedDialogStyle}
        onClick={(e) => e.stopPropagation()}
        role="dialog"
        aria-modal="true"
        aria-labelledby={ariaLabelledBy}
        aria-label={ariaLabel}
      >
        {children}
      </div>
    </div>
  );
}

export interface ModalCloseButtonProps {
  onClick: () => void;
  title?: string;
  ariaLabel?: string;
  style?: React.CSSProperties;
  className?: string;
  children?: React.ReactNode;
}

/**
 * モーダルヘッダー用の共通閉じるボタン。
 */
export function ModalCloseButton({
  onClick,
  title,
  ariaLabel = '閉じる',
  style,
  className,
  children = '✕',
}: ModalCloseButtonProps) {
  return (
    <button
      type="button"
      onClick={onClick}
      className={className}
      title={title}
      aria-label={ariaLabel}
      style={{
        background: 'transparent',
        border: 'none',
        fontSize: '1.1rem',
        cursor: 'pointer',
        color: 'var(--text-muted)',
        padding: '4px',
        borderRadius: '4px',
        lineHeight: 1,
        ...style,
      }}
    >
      {children}
    </button>
  );
}
