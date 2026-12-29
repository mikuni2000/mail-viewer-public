import React, { useState, useEffect } from 'react';
import { useQuery } from '@tanstack/react-query';
import { Modal, ModalCloseButton } from '../common/Modal';
import { domainInfoQuery } from '../../api/queries';
import {
  formatDomainInfoTooltip,
  formatDomainAge,
  formatRegistrationDate,
  splitHostForDisplay,
} from '../../types/mail';
import { formatEmailAddressAscii } from '../../utils/domainUtils';
import styles from './LinkConfirmModal.module.css';

export interface MailtoComposeData {
  to: string[];
  cc?: string[];
  bcc?: string[];
  subject?: string;
  textBody?: string;
}

export interface LinkConfirmModalProps {
  url: string | null;
  authStatus?: string | null;
  isSentOrDraft?: boolean;
  bimiLogoUrl?: string | null;
  onClose: () => void;
  onOpenMailto?: (data: MailtoComposeData) => void;
}

const SIMPLE_EMAIL_REGEX = /^[^\s@<>]+@[^\s@<>]+\.[^\s@<>]+$/;

function parseAddressList(raw: string | null): string[] {
  if (!raw) return [];
  return raw
    .split(',')
    .map((s) => s.trim())
    .filter((s) => SIMPLE_EMAIL_REGEX.test(s))
    .map(formatEmailAddressAscii);
}

function parseMailtoUrl(rawUrl: string): MailtoComposeData | null {
  const withoutScheme = rawUrl.replace(/^mailto:/i, '');
  const qIdx = withoutScheme.indexOf('?');
  const rawRecipients = qIdx >= 0 ? withoutScheme.slice(0, qIdx) : withoutScheme;
  const rawQuery = qIdx >= 0 ? withoutScheme.slice(qIdx + 1) : '';

  let decodedRecipients = rawRecipients;
  try {
    decodedRecipients = decodeURIComponent(rawRecipients);
  } catch {
    // デコード失敗時はそのまま使用
  }
  const to = parseAddressList(decodedRecipients);
  const params = new URLSearchParams(rawQuery);
  const cc = parseAddressList(params.get('cc'));
  const bcc = parseAddressList(params.get('bcc'));
  const subject = params.get('subject') || undefined;
  const textBody = params.get('body') || undefined;

  if (to.length === 0) return null;
  return {
    to,
    ...(cc.length > 0 ? { cc } : {}),
    ...(bcc.length > 0 ? { bcc } : {}),
    ...(subject ? { subject } : {}),
    ...(textBody ? { textBody } : {}),
  };
}

export function LinkConfirmModal({
  url,
  authStatus,
  isSentOrDraft = false,
  bimiLogoUrl,
  onClose,
  onOpenMailto,
}: LinkConfirmModalProps) {
  const normalizedAuth = authStatus?.trim().toUpperCase() || null;

  let targetHost = '-';
  let displayUrl = url;
  let isValid = false;
  let isMailto = false;
  let mailtoData: MailtoComposeData | null = null;
  let errorMessage = '';

  if (url) {
    if (/^mailto:/i.test(url)) {
      mailtoData = parseMailtoUrl(url);
      if (mailtoData && mailtoData.to.length > 0) {
        isMailto = true;
        isValid = true;
        const firstAddr = mailtoData.to[0];
        const atIdx = firstAddr.lastIndexOf('@');
        targetHost = atIdx >= 0 ? firstAddr.slice(atIdx + 1) : '-';
        displayUrl = mailtoData.to.join(', ');
      } else {
        errorMessage = `メールアドレスの形式が正しくありません: ${url}`;
      }
    } else {
      try {
        const parsed = new URL(url);
        if (parsed.protocol !== 'http:' && parsed.protocol !== 'https:') {
          errorMessage = `安全ではないURLスキームです: ${parsed.protocol}`;
        } else {
          targetHost = parsed.hostname;
          displayUrl = parsed.href;
          isValid = true;
        }
      } catch {
        errorMessage = `URLの形式が正しくありません: ${url}`;
      }
    }
  }

  const [copied, setCopied] = useState<boolean>(false);
  const [bimiError, setBimiError] = useState<boolean>(false);

  // URL・BIMIロゴ変更時にコピー状態および画像エラー状態をリセット
  useEffect(() => {
    setCopied(false);
    setBimiError(false);
  }, [url, bimiLogoUrl]);

  const handleCopyUrl = async () => {
    const textToCopy = displayUrl || url;
    if (!textToCopy) return;
    try {
      if (navigator.clipboard && navigator.clipboard.writeText) {
        await navigator.clipboard.writeText(textToCopy);
      } else {
        const textarea = document.createElement('textarea');
        textarea.value = textToCopy;
        document.body.appendChild(textarea);
        textarea.select();
        document.execCommand('copy');
        document.body.removeChild(textarea);
      }
      setCopied(true);
      setTimeout(() => setCopied(false), 2000);
    } catch (e) {
      console.error('Failed to copy URL:', e);
    }
  };

  // 遷移先ドメインの RDAP / WHOIS 情報（取得失敗時は非表示）
  const { data: domainInfo } = useQuery({
    ...domainInfoQuery(targetHost),
    enabled: Boolean(url) && isValid && targetHost !== '-',
  });

  if (!url) return null;

  // DMARC 認証ステータスに応じた警告判定
  const isPass = normalizedAuth === 'PASS';
  const isFail = normalizedAuth === 'FAIL' || normalizedAuth === 'SOFTFAIL';
  const isUnverified = !normalizedAuth || normalizedAuth === 'NONE';

  // 非ASCII文字ドメイン（国際化ドメイン / Punycode）の検知（ホスト名のみを対象）
  const isPunycode = targetHost.toLowerCase().includes('xn--');
  const hasNonAsciiHost = /\P{ASCII}/u.test(targetHost);
  const isNonAsciiDomain = isPunycode || hasNonAsciiHost;

  // 組織ドメイン（eTLD+1）とサブドメインの分解
  const { subdomain, registrableDomain } = splitHostForDisplay(
    targetHost,
    domainInfo?.registrableDomain
  );

  return (
    <Modal
      isOpen={Boolean(url)}
      onClose={onClose}
      zIndex={9999}
      backdropClassName={styles.backdrop}
      maxWidth="520px"
      dialogClassName={styles.dialog}
      ariaLabelledBy="link-confirm-modal-title"
    >
        {/* ヘッダー */}
        <div className={styles.header}>
          <div className={styles.heading}>
            {bimiLogoUrl && !bimiError ? (
              <div className={styles.senderLogo}>
                <img
                  src={bimiLogoUrl}
                  alt="送信元ロゴ"
                  className={styles.senderLogoImage}
                  onError={() => setBimiError(true)}
                />
              </div>
            ) : (
              <div className={styles.cautionMark}>
                !
              </div>
            )}
            <h2 id="link-confirm-modal-title" className={styles.title}>
              {isMailto ? 'メール作成の確認' : '外部ページへの移動'}
            </h2>
          </div>
          <ModalCloseButton onClick={onClose} title="閉じる" />
        </div>

        <p className={styles.description}>
          {isMailto
            ? 'メール内のメールアドレス宛にメール作成画面を開きます。宛先が正しいかご確認ください。'
            : '心当たりのないメールや不審なリンクの場合は偽サイトの疑いがあります。移動先が正規のものか確認してください。'}
        </p>

        {errorMessage && (
          <div className={styles.error}>
            {errorMessage}
          </div>
        )}

        {/* dmarc=pass 以外の場合の警告バナー（送信済み・下書きは対象外） */}
        {!isSentOrDraft && !isPass && (
          <div className={isFail ? `${styles.authWarning} ${styles.authFail}` : styles.authWarning}>
            <div className={styles.authWarningTitle}>
              <span>{isFail ? '🚨' : '⚠️'}</span>
              <span>
                {isFail
                  ? '送信元なりすまし警告 (DMARC: FAIL)'
                  : isUnverified
                  ? '送信元未認証のメール (未検証)'
                  : `送信元未合格のメール (DMARC: ${normalizedAuth})`}
              </span>
            </div>
            <div className={styles.authWarningText}>
              {isFail
                ? 'このメールは送信元が偽装（なりすまし）されている可能性が極めて高いです。リンク先はフィッシング詐欺や不正サイトの恐れがあります。'
                : isUnverified
                ? 'このメールは送信元の真正性が証明されていません（未検証）。リンク先が安全な正規サイトか慎重にご確認ください。'
                : `このメールは送信元の認証に合格していません（ステータス: ${normalizedAuth}）。リンク先が安全な正規サイトか慎重にご確認ください。`}
            </div>
          </div>
        )}

        {isValid && (
          <div className={styles.destination}>
            {/* 移動先 / 宛先 */}
            <div className={styles.hostLabel}>
              {isMailto ? '宛先ドメイン:' : '移動先:'}
            </div>
            <div className="modal-host-display">
              {subdomain && (
                <span className="modal-subdomain" title={`サブドメイン: ${subdomain.replace(/\.$/, '')}`}>
                  {subdomain}
                </span>
              )}
              <span
                className="modal-org-domain"
                title={(() => {
                  const baseTitle = `組織ドメイン (eTLD+1): ${registrableDomain}`;
                  const domainTooltip = formatDomainInfoTooltip(domainInfo ?? null);
                  return domainTooltip ? `${baseTitle}\n${domainTooltip}` : baseTitle;
                })()}
              >
                {registrableDomain}
              </span>
            </div>

            {/* 遷移先ドメインの作成日 (RDAP / WHOIS) - 警告対象（30日以内の新規取得ドメイン）の場合のみ表示 */}
            {domainInfo?.isNewlyRegistered && (
              <div className={styles.newDomain}>
                <div className={styles.newDomainTitle}>
                  🚨 新規取得ドメイン: {formatRegistrationDate(domainInfo.registrationDate)}（
                  {formatDomainAge(domainInfo.domainAgeDays)}）
                  <div className={styles.newDomainNote}>
                    作成後30日以内の新設ドメインです。フィッシング詐欺等のリスクにご注意ください。
                  </div>
                </div>
              </div>
            )}

            {/* 国際化ドメインの注意喚起バナー */}
            {isNonAsciiDomain && (
              <div className={styles.idnNotice}>
                <div className={styles.idnTitle}>
                  <span>⚠️</span>
                  <span>国際化ドメインです</span>
                </div>
                <div className={styles.idnText}>
                  日本語や類似文字などの多言語文字が使われています。見た目の偽装を防ぐため英数字表記（<code>xn--</code>）で表示しています。有名企業や正規サイトに似せたまぎらわしいリンクの可能性がありますのでご注意ください。
                </div>
              </div>
            )}

            {/* 完全なURL (スクロール可能枠) & コピー機能 */}
            <div className={styles.urlHeader}>
              <span className={styles.fieldLabel}>
                {isMailto ? '宛先メールアドレス:' : '完全なURL:'}
              </span>
              <button
                type="button"
                onClick={handleCopyUrl}
                className={copied ? `${styles.copyButton} ${styles.copied}` : styles.copyButton}
                title="URLをクリップボードにコピー"
              >
                <span>{copied ? 'コピーしました' : 'コピー'}</span>
              </button>
            </div>
            <div className={styles.url}>
              {displayUrl}
            </div>
          </div>
        )}

        {/* アクションボタン */}
        <div className={styles.actions}>
          <button
            type="button"
            className={`btn btn-secondary ${styles.cancelButton}`}
            onClick={onClose}
          >
            {isMailto ? 'キャンセル' : '移動しない'}
          </button>
          {isValid && isMailto && mailtoData ? (
            <button
              type="button"
              className={`btn btn-primary ${styles.openButton}`}
              onClick={() => {
                onOpenMailto?.(mailtoData);
                onClose();
              }}
            >
              メール作成画面を開く
            </button>
          ) : (
            isValid && (
              <a
                className={`btn btn-primary ${styles.openButton}`}
                href={url}
                target="_blank"
                rel="noopener noreferrer"
                onClick={onClose}
              >
                移動する
              </a>
            )
          )}
        </div>
    </Modal>
  );
}

