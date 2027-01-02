import React, { useEffect } from 'react';
import styles from './Toast.module.css';

export interface ToastProps {
  message: string;
  type?: 'info' | 'success' | 'warning' | 'error';
  duration?: number;
  onClose: () => void;
}

export function Toast({
  message,
  type = 'info',
  duration = 3500,
  onClose,
}: ToastProps) {
  useEffect(() => {
    if (duration <= 0) return;
    const timer = setTimeout(() => {
      onClose();
    }, duration);
    return () => clearTimeout(timer);
  }, [duration, onClose]);

  const getIcon = () => {
    switch (type) {
      case 'success':
        return '✓';
      case 'warning':
        return '⚠️';
      case 'error':
        return '✕';
      default:
        return 'ℹ️';
    }
  };

  return (
    <div
      role="status"
      aria-live="polite"
      className={`${styles.toast} ${styles[type]}`}
    >
      <span className={styles.icon}>{getIcon()}</span>
      <span className={styles.message}>
        {message}
      </span>
      <button
        type="button"
        onClick={onClose}
        className={styles.closeButton}
        aria-label="閉じる"
      >
        ✕
      </button>
    </div>
  );
}
