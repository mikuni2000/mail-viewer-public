'use client';

import React, { useState, useEffect } from 'react';
import { Modal } from '../common/Modal';
import { trackedFetch } from '../../utils/networkActivity';
import {
  DomainInfo,
  domainInfoCache,
  formatDomainInfoTooltip,
  formatDomainAge,
  formatRegistrationDate,
  splitHostForDisplay,
} from '../../types/mail';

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
    .filter((s) => SIMPLE_EMAIL_REGEX.test(s));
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
        const atIdx = firstAddr.indexOf('@');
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

  const [domainInfo, setDomainInfo] = useState<DomainInfo | null>(null);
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

  // 遷移先ドメインの RDAP / WHOIS 情報取得（インメモリキャッシュ付き）
  useEffect(() => {
    if (!url || !isValid || !targetHost || targetHost === '-') {
      setDomainInfo(null);
      return;
    }

    if (domainInfoCache.has(targetHost)) {
      setDomainInfo(domainInfoCache.get(targetHost)!);
      return;
    }

    let isMounted = true;
    setDomainInfo(null);

    trackedFetch(`/api/domain-info?domain=${encodeURIComponent(targetHost)}`)
      .then((res) => {
        if (!res.ok) throw new Error('HTTP ' + res.status);
        return res.json();
      })
      .then((data: DomainInfo) => {
        if (isMounted) {
          domainInfoCache.set(targetHost, data);
          setDomainInfo(data);
        }
      })
      .catch(() => {
        // エラー時は非表示
      });

    return () => {
      isMounted = false;
    };
  }, [url, isValid, targetHost]);

  if (!url) return null;

  // DMARC 認証ステータスに応じた警告判定
  const isPass = normalizedAuth === 'PASS';
  const isFail = normalizedAuth === 'FAIL' || normalizedAuth === 'SOFTFAIL';
  const isUnverified = !normalizedAuth || normalizedAuth === 'NONE';

  // 非ASCII文字ドメイン（国際化ドメイン / Punycode）の検知（ホスト名のみを対象）
  const isPunycode = targetHost.toLowerCase().includes('xn--');
  const hasNonAsciiHost = /[^\x00-\x7F]/.test(targetHost);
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
      backdropStyle={{
        padding: '12px',
        backgroundColor: 'rgba(15, 23, 42, 0.6)',
        backdropFilter: 'blur(2px)',
        color: 'var(--text-primary)',
      }}
      maxWidth="520px"
      dialogStyle={{
        maxHeight: '94vh',
        overflowY: 'auto',
        padding: '16px 14px',
      }}
      ariaLabelledBy="link-confirm-modal-title"
    >
        {/* ヘッダー */}
        <div
          style={{
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'space-between',
            marginBottom: '8px',
          }}
        >
          <div style={{ display: 'flex', alignItems: 'center', gap: '8px' }}>
            {bimiLogoUrl && !bimiError ? (
              <div
                style={{
                  width: '26px',
                  height: '26px',
                  borderRadius: '50%',
                  overflow: 'hidden',
                  backgroundColor: '#ffffff',
                  border: '1px solid var(--border-color)',
                  display: 'flex',
                  alignItems: 'center',
                  justifyContent: 'center',
                  flexShrink: 0,
                }}
              >
                <img
                  src={bimiLogoUrl}
                  alt="送信元ロゴ"
                  style={{
                    width: '100%',
                    height: '100%',
                    objectFit: 'contain',
                  }}
                  onError={() => setBimiError(true)}
                />
              </div>
            ) : (
              <div
                style={{
                  width: '26px',
                  height: '26px',
                  backgroundColor: '#fef3c7',
                  color: '#d97706',
                  borderRadius: '50%',
                  display: 'flex',
                  alignItems: 'center',
                  justifyContent: 'center',
                  fontWeight: 'bold',
                  fontSize: '0.95rem',
                  flexShrink: 0,
                }}
              >
                !
              </div>
            )}
            <h2
              id="link-confirm-modal-title"
              style={{ fontSize: '1.08rem', margin: 0, color: 'var(--text-primary)' }}
            >
              {isMailto ? 'メール作成の確認' : '外部ページへの移動'}
            </h2>
          </div>
          <button
            type="button"
            onClick={onClose}
            style={{
              background: 'transparent',
              border: 'none',
              fontSize: '1.1rem',
              cursor: 'pointer',
              color: 'var(--text-muted)',
              padding: '4px',
              borderRadius: '4px',
              lineHeight: 1,
              display: 'flex',
              alignItems: 'center',
              justifyContent: 'center',
            }}
            title="閉じる"
            aria-label="閉じる"
          >
            ✕
          </button>
        </div>

        <p
          style={{
            fontSize: '0.8rem',
            color: 'var(--text-secondary)',
            lineHeight: 1.45,
            margin: '0 0 10px 0',
          }}
        >
          {isMailto
            ? 'メール内のメールアドレス宛にメール作成画面を開きます。宛先が正しいかご確認ください。'
            : '心当たりのないメールや不審なリンクの場合は偽サイトの疑いがあります。移動先が正規のものか確認してください。'}
        </p>

        {errorMessage && (
          <div
            style={{
              backgroundColor: '#fee2e2',
              color: '#991b1b',
              padding: '8px 12px',
              borderRadius: '6px',
              marginBottom: '10px',
              fontSize: '0.84rem',
            }}
          >
            {errorMessage}
          </div>
        )}

        {/* dmarc=pass 以外の場合の警告バナー（送信済み・下書きは対象外） */}
        {!isSentOrDraft && !isPass && (
          <div
            style={{
              backgroundColor: isFail ? 'rgba(239, 68, 68, 0.1)' : 'rgba(245, 158, 11, 0.1)',
              borderLeft: `4px solid ${isFail ? '#ef4444' : '#f59e0b'}`,
              padding: '10px 12px',
              borderRadius: '0 8px 8px 0',
              marginBottom: '12px',
            }}
          >
            <div
              style={{
                display: 'flex',
                alignItems: 'center',
                gap: '6px',
                fontWeight: 'bold',
                color: isFail ? '#dc2626' : '#d97706',
                fontSize: '0.86rem',
                marginBottom: '4px',
              }}
            >
              <span>{isFail ? '🚨' : '⚠️'}</span>
              <span>
                {isFail
                  ? '送信元なりすまし警告 (DMARC: FAIL)'
                  : isUnverified
                  ? '送信元未認証のメール (未検証)'
                  : `送信元未合格のメール (DMARC: ${normalizedAuth})`}
              </span>
            </div>
            <div style={{ fontSize: '0.78rem', color: 'var(--text-secondary)', lineHeight: 1.45 }}>
              {isFail
                ? 'このメールは送信元が偽装（なりすまし）されている可能性が極めて高いです。リンク先はフィッシング詐欺や不正サイトの恐れがあります。'
                : isUnverified
                ? 'このメールは送信元の真正性が証明されていません（未検証）。リンク先が安全な正規サイトか慎重にご確認ください。'
                : `このメールは送信元の認証に合格していません（ステータス: ${normalizedAuth}）。リンク先が安全な正規サイトか慎重にご確認ください。`}
            </div>
          </div>
        )}

        {isValid && (
          <div
            style={{
              border: '1px solid var(--border-color)',
              borderRadius: '8px',
              padding: '10px 12px',
              marginBottom: '10px',
            }}
          >
            {/* 移動先 / 宛先 */}
            <div style={{ fontSize: '0.76rem', fontWeight: 600, color: 'var(--text-primary)', marginBottom: '4px' }}>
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
                  const domainTooltip = formatDomainInfoTooltip(domainInfo);
                  return domainTooltip ? `${baseTitle}\n${domainTooltip}` : baseTitle;
                })()}
              >
                {registrableDomain}
              </span>
            </div>

            {/* 遷移先ドメインの作成日 (RDAP / WHOIS) - 警告対象（30日以内の新規取得ドメイン）の場合のみ表示 */}
            {domainInfo?.isNewlyRegistered && (
              <div
                style={{
                  paddingTop: '6px',
                  borderTop: '1px dashed var(--border-color)',
                  marginBottom: '8px',
                }}
              >
                <div style={{ fontSize: '0.76rem', color: '#b91c1c', fontWeight: 'bold' }}>
                  🚨 新規取得ドメイン: {formatRegistrationDate(domainInfo.registrationDate)}（
                  {formatDomainAge(domainInfo.domainAgeDays)}）
                  <div
                    style={{
                      fontSize: '0.72rem',
                      fontWeight: 'normal',
                      color: '#b91c1c',
                      marginTop: '2px',
                    }}
                  >
                    作成後30日以内の新設ドメインです。フィッシング詐欺等のリスクにご注意ください。
                  </div>
                </div>
              </div>
            )}

            {/* 国際化ドメインの注意喚起バナー */}
            {isNonAsciiDomain && (
              <div
                style={{
                  backgroundColor: 'rgba(245, 158, 11, 0.12)',
                  border: '1px solid rgba(245, 158, 11, 0.4)',
                  borderRadius: '6px',
                  padding: '7px 10px',
                  marginBottom: '8px',
                  fontSize: '0.75rem',
                  lineHeight: 1.45,
                }}
              >
                <div
                  style={{
                    fontWeight: 'bold',
                    color: '#d97706',
                    display: 'flex',
                    alignItems: 'center',
                    gap: '4px',
                    marginBottom: '2px',
                  }}
                >
                  <span>⚠️</span>
                  <span>国際化ドメインです</span>
                </div>
                <div style={{ color: 'var(--text-secondary)', fontSize: '0.73rem' }}>
                  日本語や類似文字などの多言語文字が使われています。見た目の偽装を防ぐため英数字表記（<code>xn--</code>）で表示しています。有名企業や正規サイトに似せたまぎらわしいリンクの可能性がありますのでご注意ください。
                </div>
              </div>
            )}

            {/* 完全なURL (スクロール可能枠) & コピー機能 */}
            <div
              style={{
                display: 'flex',
                alignItems: 'center',
                justifyContent: 'space-between',
                marginBottom: '4px',
              }}
            >
              <span style={{ fontSize: '0.76rem', fontWeight: 600, color: 'var(--text-primary)' }}>
                {isMailto ? '宛先メールアドレス:' : '完全なURL:'}
              </span>
              <button
                type="button"
                onClick={handleCopyUrl}
                style={{
                  background: 'var(--bg-card)',
                  border: '1px solid var(--border-color)',
                  borderRadius: '4px',
                  padding: '2px 8px',
                  fontSize: '0.72rem',
                  fontWeight: 500,
                  color: copied ? '#16a34a' : 'var(--text-primary)',
                  cursor: 'pointer',
                  display: 'inline-flex',
                  alignItems: 'center',
                  lineHeight: 1.2,
                  transition: 'all 0.15s ease',
                }}
                title="URLをクリップボードにコピー"
              >
                <span>{copied ? 'コピーしました' : 'コピー'}</span>
              </button>
            </div>
            <div
              style={{
                fontSize: '0.74rem',
                fontFamily: 'monospace',
                color: 'var(--text-primary)',
                backgroundColor: 'var(--bg-card)',
                padding: '6px 8px',
                borderRadius: '6px',
                border: '1px solid var(--border-color)',
                lineHeight: 1.4,
                maxHeight: 'calc(1.4em * 3 + 14px)',
                boxSizing: 'border-box',
                overflowY: 'auto',
                wordBreak: 'break-all',
              }}
            >
              {displayUrl}
            </div>
          </div>
        )}

        {/* アクションボタン */}
        <div style={{ display: 'flex', gap: '8px', marginTop: '10px', flexWrap: 'wrap-reverse' }}>
          <button
            type="button"
            className="btn btn-secondary"
            style={{
              flex: '1 1 120px',
              padding: '10px 12px',
              fontSize: '0.88rem',
              fontWeight: 600,
              justifyContent: 'center',
              cursor: 'pointer',
            }}
            onClick={onClose}
          >
            {isMailto ? 'キャンセル' : '移動しない'}
          </button>
          {isValid && isMailto && mailtoData ? (
            <button
              type="button"
              className="btn btn-primary"
              style={{
                flex: '2 1 160px',
                padding: '10px 12px',
                fontSize: '0.88rem',
                fontWeight: 600,
                justifyContent: 'center',
                cursor: 'pointer',
              }}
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
                className="btn btn-primary"
                style={{
                  flex: '2 1 160px',
                  padding: '10px 12px',
                  fontSize: '0.88rem',
                  fontWeight: 600,
                  textAlign: 'center',
                  justifyContent: 'center',
                  textDecoration: 'none',
                }}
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

