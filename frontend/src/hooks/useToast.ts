import React, { useCallback, useRef, useState } from 'react';

export type ToastType = 'info' | 'success' | 'warning' | 'error';

export interface ToastState {
  id?: number;
  message: string;
  type?: ToastType;
}

export interface ConfirmModalConfig {
  isOpen: boolean;
  title: string;
  message: React.ReactNode;
  confirmLabel?: string;
  cancelLabel?: string;
  isDanger?: boolean;
  onConfirm: () => void;
  /** キャンセル・×・Escape で閉じたときの処理（省略時は閉じるだけ） */
  onCancel?: () => void;
}

/**
 * 共通のトースト通知・確認モーダル状態を管理するフック。
 */
export function useToast() {
  const toastIdRef = useRef(0);
  const [toast, setToast] = useState<ToastState | null>(null);
  const [confirmModalConfig, setConfirmModalConfig] = useState<ConfirmModalConfig | null>(null);

  const showToast = useCallback((message: string, type: ToastType = 'info') => {
    setToast({ id: ++toastIdRef.current, message, type });
  }, []);

  return {
    toast,
    setToast,
    showToast,
    confirmModalConfig,
    setConfirmModalConfig,
  };
}
