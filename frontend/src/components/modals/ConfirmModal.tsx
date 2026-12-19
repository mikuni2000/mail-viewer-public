'use client';

import React from 'react';
import { Modal, ModalCloseButton } from '../common/Modal';

export interface ConfirmModalProps {
  isOpen: boolean;
  title: string;
  message: React.ReactNode;
  confirmLabel?: string;
  cancelLabel?: string;
  isDanger?: boolean;
  onConfirm: () => void;
  onCancel: () => void;
}

export function ConfirmModal({
  isOpen,
  title,
  message,
  confirmLabel = '実行する',
  cancelLabel = 'キャンセル',
  isDanger = false,
  onConfirm,
  onCancel,
}: ConfirmModalProps) {
  return (
    <Modal
      isOpen={isOpen}
      onClose={onCancel}
      zIndex={1500}
      ariaLabelledBy="confirm-modal-title"
    >
        <div className="modal-header">
          <h2
            id="confirm-modal-title"
            className="modal-title"
            style={{ color: isDanger ? '#ef4444' : undefined }}
          >
            {title}
          </h2>
          <ModalCloseButton
            onClick={onCancel}
            style={{ color: 'var(--text-muted, #94a3b8)' }}
          />
        </div>

        <div
          style={{
            fontSize: '0.9rem',
            color: 'var(--text-secondary, #475569)',
            lineHeight: 1.6,
            marginBottom: '20px',
            wordBreak: 'break-word',
          }}
        >
          {message}
        </div>

        <div className="modal-footer">
          <button
            type="button"
            onClick={onCancel}
            className="btn btn-secondary"
            style={{
              padding: '8px 16px',
              borderRadius: '6px',
              fontSize: '0.88rem',
              cursor: 'pointer',
            }}
          >
            {cancelLabel}
          </button>
          <button
            type="button"
            onClick={onConfirm}
            className={isDanger ? 'btn btn-danger' : 'btn btn-primary'}
            style={{
              padding: '8px 18px',
              borderRadius: '6px',
              fontSize: '0.88rem',
              fontWeight: 600,
              cursor: 'pointer',
              backgroundColor: isDanger ? '#ef4444' : undefined,
              color: isDanger ? '#ffffff' : undefined,
              border: isDanger ? 'none' : undefined,
            }}
          >
            {confirmLabel}
          </button>
        </div>
    </Modal>
  );
}
