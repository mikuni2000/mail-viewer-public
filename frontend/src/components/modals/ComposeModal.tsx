import React, { useEffect, useRef, useState } from 'react';
import {
  ComposeMode,
  DraftSaveResult,
  SendMailRequest,
  SendMailResult,
} from '../../types/mail';
import {
  ComposeInitialData,
  isValidEmailInput,
} from '../../utils/composeHelpers';
import { isImeComposing } from '../../utils/keyboard';
import { useModalWheelLock } from '../../hooks/useModalWheelLock';
import { fetchSourceAttachments, saveDraft, sendMail } from '../../api/mailService';
import { PaperclipIcon, SendIcon } from '../common/MailIcons';
import styles from './ComposeModal.module.css';

export interface ComposeModalProps {
  isOpen: boolean;
  variant: 'pc' | 'mobile';
  initialData: ComposeInitialData | null;
  onClose: () => void;
  onSent: (result: SendMailResult) => void;
  onDraftSaved: (result: DraftSaveResult) => void;
}

interface AddressChipInputProps {
  label: string;
  addresses: string[];
  onChange: (next: string[]) => void;
  placeholder?: string;
  disabled?: boolean;
}

function AddressChipInput({
  label,
  addresses,
  onChange,
  placeholder = 'example@domain.com',
  disabled = false,
}: AddressChipInputProps) {
  const [inputVal, setInputVal] = useState('');
  const inputRef = useRef<HTMLInputElement>(null);

  const commitTokens = (raw: string) => {
    const tokens = raw
      .split(/[,;\n]+/)
      .map((s) => s.trim())
      .filter(Boolean);
    if (tokens.length === 0) return;
    const next = [...addresses];
    for (const token of tokens) {
      if (!next.includes(token)) {
        next.push(token);
      }
    }
    onChange(next);
    setInputVal('');
  };

  const handleKeyDown = (e: React.KeyboardEvent<HTMLInputElement>) => {
    if (isImeComposing(e)) return;
    if (e.key === 'Enter' || e.key === ',' || e.key === ';') {
      if (inputVal.trim()) {
        e.preventDefault();
        commitTokens(inputVal);
      } else if (e.key === 'Enter') {
        e.preventDefault();
      }
    } else if (e.key === 'Backspace' && !inputVal && addresses.length > 0) {
      onChange(addresses.slice(0, -1));
    }
  };

  return (
    <div className="compose-field-row">
      <span className="compose-field-label">{label}</span>
      <div
        className="compose-chip-box"
        onClick={() => inputRef.current?.focus()}
      >
        {addresses.map((addr, idx) => {
          const valid = isValidEmailInput(addr);
          return (
            <span
              key={`${addr}-${idx}`}
              className={`compose-chip ${valid ? '' : 'invalid'}`}
              title={valid ? addr : 'メールアドレス形式が不正です'}
            >
              <span className="compose-chip-text">{addr}</span>
              {!disabled && (
                <button
                  type="button"
                  className="compose-chip-remove"
                  onClick={(e) => {
                    e.stopPropagation();
                    onChange(addresses.filter((_, i) => i !== idx));
                  }}
                  aria-label={`${addr} を削除`}
                >
                  ×
                </button>
              )}
            </span>
          );
        })}
        <input
          ref={inputRef}
          type="text"
          className="compose-chip-input"
          value={inputVal}
          disabled={disabled}
          placeholder={addresses.length === 0 ? placeholder : ''}
          onChange={(e) => setInputVal(e.target.value)}
          onKeyDown={handleKeyDown}
          onBlur={() => {
            if (inputVal.trim()) commitTokens(inputVal);
          }}
        />
      </div>
    </div>
  );
}

function getModeTitle(mode: ComposeMode): string {
  switch (mode) {
    case 'reply':
      return '返信';
    case 'replyAll':
      return '全員に返信';
    case 'forward':
      return '転送';
    case 'draft':
      return '下書きの編集';
    default:
      return '新規メール作成';
  }
}

function formatFileSize(bytes: number): string {
  if (bytes < 1024) return `${bytes} B`;
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`;
  return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
}

export function ComposeModal({
  isOpen,
  variant,
  initialData,
  onClose,
  onSent,
  onDraftSaved,
}: ComposeModalProps) {
  const [to, setTo] = useState<string[]>([]);
  const [cc, setCc] = useState<string[]>([]);
  const [bcc, setBcc] = useState<string[]>([]);
  const [showCcBcc, setShowCcBcc] = useState(false);
  const [subject, setSubject] = useState('');
  const [textBody, setTextBody] = useState('');
  const [inReplyTo, setInReplyTo] = useState<string | null>(null);
  const [references, setReferences] = useState<string | null>(null);
  const [draftUid, setDraftUid] = useState<number | null>(null);
  const [draftFolder, setDraftFolder] = useState<string | null>(null);
  const [files, setFiles] = useState<File[]>([]);
  const [sourceAttachmentState, setSourceAttachmentState] = useState<'ready' | 'loading' | 'error'>('ready');
  const [sourceAttachmentAttempt, setSourceAttachmentAttempt] = useState(0);
  const [isMinimized, setIsMinimized] = useState(false);
  const [isDragging, setIsDragging] = useState(false);
  const [sending, setSending] = useState(false);
  const [savingDraft, setSavingDraft] = useState(false);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);
  const [isDirty, setIsDirty] = useState(false);

  const fileInputRef = useRef<HTMLInputElement>(null);
  const bodyTextareaRef = useRef<HTMLTextAreaElement>(null);
  const [backdrop, setBackdrop] = useState<HTMLDivElement | null>(null);

  useModalWheelLock(isMinimized ? null : backdrop);

  useEffect(() => {
    if (!isOpen || !initialData) return;
    setTo(initialData.to || []);
    setCc(initialData.cc || []);
    setBcc(initialData.bcc || []);
    setShowCcBcc(
      (initialData.cc && initialData.cc.length > 0) ||
        (initialData.bcc && initialData.bcc.length > 0)
    );
    setSubject(initialData.subject || '');
    setTextBody(initialData.textBody || '');
    setInReplyTo(initialData.inReplyTo || null);
    setReferences(initialData.references || null);
    setDraftUid(initialData.draftUid ?? null);
    setDraftFolder(initialData.draftFolder ?? null);
    setFiles([]);
    setIsMinimized(false);
    setErrorMsg(null);
    setIsDirty(false);

    if (initialData.mode === 'reply' || initialData.mode === 'replyAll') {
      setTimeout(() => {
        const el = bodyTextareaRef.current;
        if (el) {
          el.focus();
          el.setSelectionRange(0, 0);
          el.scrollTop = 0;
        }
      }, 60);
    }
  }, [isOpen, initialData]);

  // 元のメールの添付を引き継ぐ（上の初期化で files が空になった後に実行される）
  useEffect(() => {
    const source = initialData?.sourceAttachments;
    if (!isOpen || !source || source.items.length === 0) {
      setSourceAttachmentState('ready');
      return;
    }
    let cancelled = false;
    setSourceAttachmentState('loading');
    fetchSourceAttachments(source.uid, source.folder, source.items, initialData?.accountId).then(
      (restored) => {
        if (cancelled) return;
        setFiles((prev) => [...restored, ...prev]);
        setSourceAttachmentState('ready');
      },
      () => {
        if (!cancelled) setSourceAttachmentState('error');
      }
    );
    return () => {
      cancelled = true;
    };
  }, [isOpen, initialData, sourceAttachmentAttempt]);

  // PC版の最小化中を除き、Escapeキーは誤閉じ防止のため確認付きまたは無効（最小化時は何もしない）
  useEffect(() => {
    if (!isOpen || variant !== 'mobile') return;
    window.history.pushState({ composeOpen: true }, '');
    const handlePopState = () => {
      onClose();
    };
    window.addEventListener('popstate', handlePopState);
    return () => {
      window.removeEventListener('popstate', handlePopState);
    };
  }, [isOpen, variant, onClose]);

  if (!isOpen || !initialData) return null;

  const { mode, accountId, fromAddress, notice } = initialData;
  const busy = sending || savingDraft;
  // 添付が揃う前に保存・送信すると、添付が欠けたり元の下書きごと失われたりするため操作させない
  const submitDisabled = busy || sourceAttachmentState !== 'ready';

  const buildPayload = (): SendMailRequest => ({
    to,
    cc,
    bcc,
    subject,
    textBody,
    inReplyTo,
    references,
    draftUid,
    draftFolder,
  });

  const handleAttemptClose = () => {
    if (busy) return;
    if (isDirty || files.length > 0) {
      const ok = window.confirm('作成中の内容は保存されていません。閉じてもよろしいですか？');
      if (!ok) return;
    }
    onClose();
  };

  const handleSend = async () => {
    setErrorMsg(null);
    const totalRecipients = to.length + cc.length + bcc.length;
    if (totalRecipients === 0) {
      setErrorMsg('宛先（To / Cc / Bcc）を1件以上入力してください。');
      return;
    }
    const invalidAddrs = [...to, ...cc, ...bcc].filter((a) => !isValidEmailInput(a));
    if (invalidAddrs.length > 0) {
      setErrorMsg(`メールアドレスの形式が正しくありません: ${invalidAddrs.join(', ')}`);
      return;
    }
    if (!subject.trim()) {
      const ok = window.confirm('件名が空のまま送信しますか？');
      if (!ok) return;
    }

    setSending(true);
    try {
      const result = await sendMail(buildPayload(), files, accountId);
      setIsDirty(false);
      onSent(result);
    } catch (e: unknown) {
      setErrorMsg(e instanceof Error ? e.message : '送信に失敗しました');
    } finally {
      setSending(false);
    }
  };

  const handleSaveDraft = async () => {
    setErrorMsg(null);
    const invalidAddrs = [...to, ...cc, ...bcc].filter((a) => !isValidEmailInput(a));
    if (invalidAddrs.length > 0) {
      setErrorMsg(`メールアドレスの形式が正しくありません: ${invalidAddrs.join(', ')}`);
      return;
    }

    setSavingDraft(true);
    try {
      const result = await saveDraft(buildPayload(), files, accountId);
      if (result.uid != null) {
        setDraftUid(result.uid);
      }
      if (result.folder) {
        setDraftFolder(result.folder);
      }
      setIsDirty(false);
      onDraftSaved(result);
    } catch (e: unknown) {
      setErrorMsg(e instanceof Error ? e.message : '下書きの保存に失敗しました');
    } finally {
      setSavingDraft(false);
    }
  };

  const addFiles = (incoming: FileList | null) => {
    if (!incoming || incoming.length === 0) return;
    const added = Array.from(incoming);
    setFiles((prev) => [...prev, ...added]);
    setIsDirty(true);
  };

  // PC版 最小化バー表示
  if (variant === 'pc' && isMinimized) {
    const titleLabel = subject.trim() || getModeTitle(mode);
    return (
      <div className="compose-minimized-bar" role="region" aria-label="最小化されたメール作成">
        <button
          type="button"
          className="compose-minimized-restore"
          onClick={() => setIsMinimized(false)}
          title="作成ウィンドウを開く"
        >
          <span className="compose-minimized-badge">{getModeTitle(mode)}</span>
          <span className="compose-minimized-title">{titleLabel}</span>
          {to.length > 0 && (
            <span className="compose-minimized-to">({to.length}件)</span>
          )}
        </button>
        <div className="compose-minimized-actions">
          <button
            type="button"
            className="compose-icon-btn"
            onClick={() => setIsMinimized(false)}
            title="元のサイズに戻す"
            aria-label="元のサイズに戻す"
          >
            □
          </button>
          <button
            type="button"
            className="compose-icon-btn"
            onClick={handleAttemptClose}
            title="閉じる"
            aria-label="閉じる"
          >
            ✕
          </button>
        </div>
      </div>
    );
  }

  return (
    <div
      ref={setBackdrop}
      className={variant === 'mobile' ? 'compose-mobile-overlay' : 'compose-pc-backdrop'}
      role="dialog"
      aria-modal="true"
      aria-label={getModeTitle(mode)}
    >
      <div
        className={`compose-window ${variant === 'mobile' ? 'mobile' : 'pc'} ${isDragging ? 'dragging' : ''}`}
        onDragOver={(e) => {
          e.preventDefault();
          setIsDragging(true);
        }}
        onDragLeave={() => setIsDragging(false)}
        onDrop={(e) => {
          e.preventDefault();
          setIsDragging(false);
          addFiles(e.dataTransfer.files);
        }}
      >
        {/* ヘッダー */}
        <div className="compose-header">
          <div className="compose-header-left">
            {variant === 'mobile' && (
              <button
                type="button"
                className="compose-icon-btn"
                onClick={handleAttemptClose}
                disabled={busy}
                aria-label="閉じる"
              >
                ←
              </button>
            )}
            <span className="compose-header-title">{getModeTitle(mode)}</span>
            {fromAddress && (
              <span className="compose-from-badge" title={`送信元: ${fromAddress}`}>
                From: {fromAddress}
              </span>
            )}
          </div>
          <div className="compose-header-actions">
            {variant === 'pc' && (
              <button
                type="button"
                className="compose-icon-btn"
                onClick={() => setIsMinimized(true)}
                disabled={busy}
                title="最小化（他のメールを参照）"
                aria-label="最小化"
              >
                ＿
              </button>
            )}
            {variant === 'pc' && (
              <button
                type="button"
                className="compose-icon-btn"
                onClick={handleAttemptClose}
                disabled={busy}
                title="閉じる"
                aria-label="閉じる"
              >
                ✕
              </button>
            )}
          </div>
        </div>

        {/* エラーバナー */}
        {errorMsg && (
          <div className="compose-error-banner" role="alert">
            <span>{errorMsg}</span>
            <button
              type="button"
              className="compose-error-close"
              onClick={() => setErrorMsg(null)}
              aria-label="エラーを閉じる"
            >
              ✕
            </button>
          </div>
        )}

        {notice && (
          <div className="compose-notice-banner" role="note">
            {notice}
          </div>
        )}

        {/* 宛先・件名フォーム */}
        <div className="compose-meta-fields">
          <div className="compose-to-wrapper">
            <AddressChipInput
              label="宛先"
              addresses={to}
              disabled={busy}
              onChange={(next) => {
                setTo(next);
                setIsDirty(true);
              }}
            />
            {!showCcBcc && (
              <button
                type="button"
                className="compose-cc-toggle"
                onClick={() => setShowCcBcc(true)}
              >
                Cc/Bcc
              </button>
            )}
          </div>

          {showCcBcc && (
            <>
              <AddressChipInput
                label="Cc"
                addresses={cc}
                disabled={busy}
                onChange={(next) => {
                  setCc(next);
                  setIsDirty(true);
                }}
              />
              <AddressChipInput
                label="Bcc"
                addresses={bcc}
                disabled={busy}
                onChange={(next) => {
                  setBcc(next);
                  setIsDirty(true);
                }}
              />
            </>
          )}

          <div className="compose-field-row">
            <label className="compose-field-label" htmlFor="compose-subject-input">
              件名
            </label>
            <input
              id="compose-subject-input"
              type="text"
              className="compose-subject-input"
              value={subject}
              disabled={busy}
              placeholder="件名を入力"
              onChange={(e) => {
                setSubject(e.target.value);
                setIsDirty(true);
              }}
            />
          </div>
        </div>

        {/* 本文エリア */}
        <div className="compose-body-wrapper">
          <textarea
            ref={bodyTextareaRef}
            className="compose-body-textarea"
            value={textBody}
            disabled={busy}
            placeholder="メッセージ本文を入力..."
            onChange={(e) => {
              setTextBody(e.target.value);
              setIsDirty(true);
            }}
          />
        </div>

        {sourceAttachmentState === 'loading' && (
          <div className="compose-attachments-bar" role="status">
            元のメールの添付ファイルを読み込み中...
          </div>
        )}
        {sourceAttachmentState === 'error' && (
          <div className="compose-error-banner" role="alert">
            <span>元のメールの添付ファイルを読み込めませんでした。添付が失われるのを防ぐため、保存と送信を停止しています。</span>
            <button
              type="button"
              className={`btn btn-outline ${styles.noticeButton}`}
              onClick={() => setSourceAttachmentAttempt((n) => n + 1)}
            >
              再試行
            </button>
            {mode === 'forward' && (
              <button
                type="button"
                className={`btn btn-outline ${styles.noticeButton}`}
                onClick={() => setSourceAttachmentState('ready')}
              >
                添付せずに続ける
              </button>
            )}
          </div>
        )}

        {/* 添付ファイル一覧 */}
        {files.length > 0 && (
          <div className="compose-attachments-bar">
            {files.map((file, idx) => (
              <div key={`${file.name}-${idx}`} className="compose-attachment-pill">
                <span className="compose-attachment-name" title={file.name}>
                  📎 {file.name}
                </span>
                <span className="compose-attachment-size">
                  ({formatFileSize(file.size)})
                </span>
                {!busy && (
                  <button
                    type="button"
                    className="compose-attachment-remove"
                    onClick={() => {
                      setFiles(files.filter((_, i) => i !== idx));
                      setIsDirty(true);
                    }}
                    aria-label={`${file.name} を削除`}
                  >
                    ✕
                  </button>
                )}
              </div>
            ))}
          </div>
        )}

        {/* フッター */}
        <div className="compose-footer">
          <div className="compose-footer-left">
            <button
              type="button"
              className="btn btn-outline"
              onClick={handleAttemptClose}
              disabled={busy}
            >
              破棄
            </button>
          </div>
          <div className="compose-footer-right">
            <input
              ref={fileInputRef}
              type="file"
              multiple
              hidden
              onChange={(e) => {
                addFiles(e.target.files);
                e.target.value = '';
              }}
            />
            <button
              type="button"
              className={`btn btn-secondary compose-attach-btn ${styles.attachButton}`}
              onClick={() => fileInputRef.current?.click()}
              disabled={busy}
              title="ファイルを添付"
            >
              <PaperclipIcon size={14} />
              <span>添付</span>
            </button>
            <button
              type="button"
              className="btn btn-secondary compose-draft-btn"
              onClick={handleSaveDraft}
              disabled={submitDisabled}
            >
              {savingDraft ? '保存中...' : '下書き保存'}
            </button>
            <button
              type="button"
              className={`btn compose-send-btn ${styles.sendButton}`}
              onClick={handleSend}
              disabled={submitDisabled}
            >
              <SendIcon size={14} />
              <span>{sending ? '送信中...' : '送信'}</span>
            </button>
          </div>
        </div>
      </div>
    </div>
  );
}
