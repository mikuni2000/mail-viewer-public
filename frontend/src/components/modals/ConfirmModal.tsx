import React from 'react';
import { Modal, ModalCloseButton } from '../common/Modal';
import styles from './ConfirmModal.module.css';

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
            className={isDanger ? `modal-title ${styles.dangerTitle}` : 'modal-title'}
          >
            {title}
          </h2>
          <ModalCloseButton onClick={onCancel} />
        </div>

        <div className={styles.message}>
          {message}
        </div>

        <div className="modal-footer">
          <button
            type="button"
            onClick={onCancel}
            className={`btn btn-secondary ${styles.cancelButton}`}
          >
            {cancelLabel}
          </button>
          <button
            type="button"
            onClick={onConfirm}
            className={
              isDanger
                ? `btn btn-danger ${styles.dangerButton}`
                : `btn btn-primary ${styles.confirmButton}`
            }
          >
            {confirmLabel}
          </button>
        </div>
    </Modal>
  );
}
