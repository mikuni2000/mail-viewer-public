import React, { useState } from 'react';
import { Modal, ModalCloseButton } from '../common/Modal';
import { parseSenderInput } from '../../utils/senderInput';
import styles from './FolderInputModal.module.css';

interface SenderAddFormProps {
  onAdd: (value: string) => void;
  onClose: () => void;
}

function SenderAddForm({ onAdd, onClose }: SenderAddFormProps) {
  const [text, setText] = useState('');
  const [error, setError] = useState('');

  const handleSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    const result = parseSenderInput(text);
    if ('error' in result) {
      setError(result.error);
    } else {
      onAdd(result.value);
    }
  };

  return (
    <>
      <div className={`modal-header ${styles.header}`}>
        <h3 id="sender-add-modal-title" className="modal-title">
          差出人の追加
        </h3>
        <ModalCloseButton onClick={onClose} className={styles.closeButton} />
      </div>
      <form onSubmit={handleSubmit}>
        <div className={styles.field}>
          <label htmlFor="sender-add-input" className={styles.label}>
            ドメインかアドレス
          </label>
          <input
            id="sender-add-input"
            type="text"
            inputMode="email"
            autoCapitalize="none"
            autoComplete="off"
            spellCheck={false}
            autoFocus
            placeholder="例: name@shop.example"
            className={styles.input}
            value={text}
            onChange={(e) => {
              setText(e.target.value);
              setError('');
            }}
          />
        </div>
        {error && (
          <div role="alert" className={styles.error}>
            {error}
          </div>
        )}
        <div className={`modal-footer ${styles.footer}`}>
          <button type="button" className={`btn btn-secondary ${styles.cancelButton}`} onClick={onClose}>
            キャンセル
          </button>
          <button type="submit" className={`btn btn-primary ${styles.submitButton}`} disabled={!text.trim()}>
            追加
          </button>
        </div>
      </form>
    </>
  );
}

/** メールが届いていない差出人も設定できるよう、ドメインやアドレスを入力して追加するモーダル */
export function SenderAddModal({ isOpen, ...formProps }: SenderAddFormProps & { isOpen: boolean }) {
  return (
    <Modal
      isOpen={isOpen}
      onClose={formProps.onClose}
      maxWidth="400px"
      zIndex={1500}
      ariaLabelledBy="sender-add-modal-title"
    >
      <SenderAddForm {...formProps} />
    </Modal>
  );
}
