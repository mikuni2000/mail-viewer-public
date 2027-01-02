import React from 'react';
import type { ListUnsubscribeInfo } from '../../types/mail';
import { Modal, ModalCloseButton } from '../common/Modal';
import styles from './UnsubscribeInfoModal.module.css';

export interface UnsubscribeInfoModalProps {
  isOpen: boolean;
  onClose: () => void;
  rawAllHeaders?: string | null;
  unsubscribeInfo: ListUnsubscribeInfo;
}

export function UnsubscribeInfoModal({
  isOpen,
  onClose,
  rawAllHeaders,
  unsubscribeInfo,
}: UnsubscribeInfoModalProps) {
  const mailtoAddress = unsubscribeInfo.mailtoUrl
    ? unsubscribeInfo.mailtoUrl.replace(/^mailto:/i, '')
    : null;

  return (
    <Modal
      isOpen={isOpen}
      onClose={onClose}
      zIndex={1050}
      maxWidth="520px"
      ariaLabelledBy="unsubscribe-info-modal-title"
    >
      <div className="modal-header">
        <h2 id="unsubscribe-info-modal-title" className="modal-title">
          配信停止（未実装）
        </h2>
        <ModalCloseButton onClick={onClose} />
      </div>

      <div className={styles.unsubscribeBody}>
        <p>配信停止の自動実行機能は未実装です。</p>

        {rawAllHeaders == null ? (
          <div className={styles.notice}>
            ヘッダー情報を読み込み中です...
          </div>
        ) : unsubscribeInfo.httpsUrl || mailtoAddress ? (
          <>
            <div className={styles.method}>
              方式:{' '}
              <span className={styles.methodName}>
                {unsubscribeInfo.isOneClickSupported
                  ? 'ワンクリック配信停止 (RFC 8058)'
                  : 'List-Unsubscribe (RFC 2369)'}
              </span>
            </div>

            {unsubscribeInfo.httpsUrl && (
              <div className={styles.target}>
                <span className={styles.targetLabel}>
                  連携先 URL
                </span>
                <div className={styles.targetValue}>
                  {unsubscribeInfo.httpsUrl}
                </div>
              </div>
            )}

            {!unsubscribeInfo.httpsUrl && mailtoAddress && (
              <div className={styles.target}>
                <span className={styles.targetLabel}>
                  連携先メールアドレス
                </span>
                <div className={styles.targetValue}>
                  {mailtoAddress}
                </div>
              </div>
            )}
          </>
        ) : (
          <div className={styles.notice}>
            ヘッダーから連携先の URL・メールアドレスを取得できませんでした。
          </div>
        )}
      </div>

      <div className="modal-footer">
        <button
          type="button"
          className={`btn btn-secondary ${styles.closeButton}`}
          onClick={onClose}
        >
          閉じる
        </button>
      </div>
    </Modal>
  );
}
