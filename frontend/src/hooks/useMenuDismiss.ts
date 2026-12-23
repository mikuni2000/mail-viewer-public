'use client';

import { RefObject, useEffect, useRef } from 'react';

export interface UseMenuDismissOptions {
  isOpen: boolean;
  onClose: () => void;
  /** 外側クリック判定から除外する要素の ref 配列（未指定時は外側クリック監視を行わない） */
  refs?: Array<RefObject<HTMLElement | null> | undefined>;
  /** Escape キーで閉じるか（デフォルト: true） */
  closeOnEscape?: boolean;
  /** スクロール・リサイズ時に閉じるか（デフォルト: false） */
  closeOnScrollOrResize?: boolean;
}

/**
 * メニュー・ドロップダウン共通の閉じる処理（外側クリック / Escapeキー / スクロール・リサイズ）。
 */
export function useMenuDismiss({
  isOpen,
  onClose,
  refs,
  closeOnEscape = true,
  closeOnScrollOrResize = false,
}: UseMenuDismissOptions) {
  const onCloseRef = useRef(onClose);
  const refsRef = useRef(refs);
  onCloseRef.current = onClose;
  refsRef.current = refs;

  const hasRefs = Boolean(refs && refs.length > 0);

  useEffect(() => {
    if (!isOpen) return;

    const handleMouseDown = (e: MouseEvent) => {
      const targetRefs = refsRef.current;
      if (!targetRefs || targetRefs.length === 0) return;
      const target = e.target as Node;
      const isInside = targetRefs.some((ref) => ref?.current && ref.current.contains(target));
      if (!isInside) {
        onCloseRef.current();
      }
    };

    const handleKeyDown = (e: KeyboardEvent) => {
      if (closeOnEscape && e.key === 'Escape') {
        onCloseRef.current();
      }
    };

    const handleScrollOrResize = () => {
      onCloseRef.current();
    };

    const handleWindowBlur = () => {
      onCloseRef.current();
    };

    if (hasRefs) {
      document.addEventListener('mousedown', handleMouseDown);
      window.addEventListener('blur', handleWindowBlur);
    }
    if (closeOnEscape) {
      document.addEventListener('keydown', handleKeyDown);
    }
    if (closeOnScrollOrResize) {
      window.addEventListener('resize', handleScrollOrResize);
      window.addEventListener('scroll', handleScrollOrResize, true);
    }

    return () => {
      if (hasRefs) {
        document.removeEventListener('mousedown', handleMouseDown);
        window.removeEventListener('blur', handleWindowBlur);
      }
      if (closeOnEscape) {
        document.removeEventListener('keydown', handleKeyDown);
      }
      if (closeOnScrollOrResize) {
        window.removeEventListener('resize', handleScrollOrResize);
        window.removeEventListener('scroll', handleScrollOrResize, true);
      }
    };
  }, [isOpen, hasRefs, closeOnEscape, closeOnScrollOrResize]);
}
