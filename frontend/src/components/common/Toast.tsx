'use client';

import React, { useEffect } from 'react';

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

  const getBorderColor = () => {
    switch (type) {
      case 'success':
        return '#10b981';
      case 'warning':
        return '#f59e0b';
      case 'error':
        return '#ef4444';
      default:
        return 'var(--primary, #3b82f6)';
    }
  };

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
      style={{
        position: 'fixed',
        bottom: '24px',
        right: '24px',
        zIndex: 2000,
        backgroundColor: 'var(--bg-card, #ffffff)',
        color: 'var(--text-primary, #1e293b)',
        borderRadius: '8px',
        boxShadow: '0 10px 25px -5px rgba(0, 0, 0, 0.25), 0 8px 10px -6px rgba(0, 0, 0, 0.2)',
        border: '1px solid var(--border-color, #e2e8f0)',
        borderLeft: `4px solid ${getBorderColor()}`,
        padding: '12px 16px',
        display: 'flex',
        alignItems: 'center',
        gap: '12px',
        maxWidth: '420px',
        minWidth: '280px',
        boxSizing: 'border-box',
        animation: 'slideUpFade 0.2s cubic-bezier(0.16, 1, 0.3, 1)',
      }}
    >
      <span style={{ fontSize: '1.1rem', flexShrink: 0 }}>{getIcon()}</span>
      <span
        style={{
          fontSize: '0.88rem',
          lineHeight: 1.4,
          flex: 1,
          wordBreak: 'break-word',
          fontWeight: 500,
        }}
      >
        {message}
      </span>
      <button
        type="button"
        onClick={onClose}
        style={{
          background: 'transparent',
          border: 'none',
          color: 'var(--text-muted, #94a3b8)',
          cursor: 'pointer',
          padding: '2px 4px',
          fontSize: '1rem',
          lineHeight: 1,
          borderRadius: '4px',
          flexShrink: 0,
        }}
        aria-label="閉じる"
      >
        ✕
      </button>
    </div>
  );
}
