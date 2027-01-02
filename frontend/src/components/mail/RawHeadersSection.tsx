import React, { useMemo } from 'react';
import {
  MailDetail,
  DomainInfo,
  AuthStatus,
  getReceivedDate,
  isBeforeDmarcSupport,
  formatRegistrationDate,
  formatMailDate,
  getDmarcStatusExplanation,
  toAsciiDomain,
} from '../../types/mail';
import styles from './RawHeadersSection.module.css';

export interface DetailDateActionsProps {
  hasBothParts: boolean;
  currentFormat: 'html' | 'text';
  onChangeFormat: (format: 'html' | 'text') => void;
  hasRawHeaders: boolean;
  showRawHeaders: boolean;
  onToggleRawHeaders: () => void;
}

export function DetailDateActions({
  hasBothParts,
  currentFormat,
  onChangeFormat,
  hasRawHeaders,
  showRawHeaders,
  onToggleRawHeaders,
}: DetailDateActionsProps) {
  return (
    <div className="detail-date-actions">
      {hasBothParts && (
        <div className="format-toggle-group" role="group" aria-label="本文表示形式">
          <button
            type="button"
            className={`btn-format-toggle ${currentFormat === 'html' ? 'active' : ''}`}
            onClick={() => onChangeFormat('html')}
            title="HTML形式で表示"
          >
            HTML
          </button>
          <button
            type="button"
            className={`btn-format-toggle ${currentFormat === 'text' ? 'active' : ''}`}
            onClick={() => onChangeFormat('text')}
            title="テキスト形式で表示"
          >
            テキスト
          </button>
        </div>
      )}
      {hasRawHeaders && (
        <span className={styles.toggleSlot}>
          <button
            type="button"
            className={`btn-text-link ${styles.link}`}
            aria-expanded={showRawHeaders}
            onClick={onToggleRawHeaders}
            title={showRawHeaders ? 'メール詳細を閉じる' : 'メール詳細および全ヘッダーを表示'}
          >
            {showRawHeaders ? '閉じる' : '詳細'}
          </button>
        </span>
      )}
    </div>
  );
}

export interface RawHeadersPanelProps {
  detail: MailDetail;
  isSentOrDraft: boolean;
  shouldShowDomainAge?: boolean;
  authDomainLoading?: boolean;
  authDomainInfo?: DomainInfo | null;
  showRawHeaders: boolean;
  isMobile?: boolean;
}

function formatAuthItemText(status?: string | null, domain?: string | null, fallback = '未検出'): string {
  const s = status ? status.toUpperCase() : fallback;
  const d = domain?.trim();
  const asciiDomain = d ? toAsciiDomain(d) : '';
  return asciiDomain ? `${s} (${asciiDomain})` : s;
}

function formatSpfItemText(spf?: AuthStatus | null): string {
  if (!spf) return '未検出';
  const s = spf.status ? spf.status.toUpperCase() : '未検出';
  const parts: string[] = [];
  if (spf.domain?.trim()) {
    parts.push(toAsciiDomain(spf.domain.trim()));
  }
  if (spf.ip?.trim()) {
    parts.push(`IP: ${spf.ip.trim()}`);
  }
  return parts.length > 0 ? `${s} (${parts.join(', ')})` : s;
}

function isAuthPass(status?: string | null): boolean {
  return status?.toLowerCase() === 'pass';
}

function formatDmarcItemText(authResult: MailDetail['authResult'], receivedDate: string | null, fromDomain?: string | null): string {
  const status = authResult?.dmarc?.status;
  const rawDomain = (authResult?.dmarc?.domain || fromDomain)?.trim();
  const domain = rawDomain ? toAsciiDomain(rawDomain) : '';
  const s = status
    ? status.toUpperCase()
    : isBeforeDmarcSupport(receivedDate)
    ? '未検証 (対応前)'
    : '未検出';
  return domain ? `${s} (${domain})` : s;
}

export function RawHeadersPanel({
  detail,
  isSentOrDraft,
  shouldShowDomainAge = false,
  authDomainLoading = false,
  authDomainInfo = null,
  showRawHeaders,
  isMobile = false,
}: RawHeadersPanelProps) {
  const [isRawExpanded, setIsRawExpanded] = React.useState(false);

  React.useEffect(() => {
    setIsRawExpanded(false);
  }, [detail.uid]);

  const rawAllHeaders = detail.rawAllHeaders;
  const parsedHeaderRows = useMemo(() => {
    if (!rawAllHeaders) return [];
    const entries: { name: string | null; value: string }[] = [];
    const headerLineRegex = /^([!#$%&'*+\-.^_`|~0-9A-Za-z]+):(.*)$/;
    for (const rawLine of rawAllHeaders.replace(/\r\n/g, '\n').split('\n')) {
      if (!rawLine && entries.length === 0) continue;
      const match = rawLine.match(headerLineRegex);
      if (match) {
        entries.push({ name: match[1], value: match[2] });
      } else if (entries.length > 0 && rawLine !== '') {
        entries[entries.length - 1].value += `\n${rawLine}`;
      } else if (rawLine !== '') {
        entries.push({ name: null, value: rawLine });
      }
    }
    return entries;
  }, [rawAllHeaders]);

  if (!showRawHeaders) {
    return null;
  }

  const bimiStatus = detail.authResult?.bimi?.status?.toLowerCase();
  const shouldShowBimi = Boolean(detail.authResult?.bimi && bimiStatus && bimiStatus !== 'none');

  return (
    <div className={`auth-details-content ${styles.panel}`}>
      {/* 1項目1行のリスト式詳細 */}
      <div className={`detail-info-list ${isMobile ? 'mobile-detail-info-list' : ''}`}>
        {/* 作成日時 (Dateヘッダー) */}
        {detail.sentDate && (
          <div className="detail-info-row">
            <span className="detail-info-label">作成日時:</span>
            <div className="detail-info-value">
              <span>{formatMailDate(detail.sentDate)}</span>
            </div>
          </div>
        )}

        {/* 送信ドメイン認証詳細 (受信メールのみ) */}
        {!isSentOrDraft && (
          <>
            {/* SPF */}
            <div className="detail-info-row">
              <span className="detail-info-label">SPF:</span>
              <div className="detail-info-value">
                <span className={`auth-text-result ${!isAuthPass(detail.authResult?.spf?.status) ? 'auth-text-not-pass' : ''}`}>
                  {formatSpfItemText(detail.authResult?.spf)}
                </span>
                <span className="detail-info-desc">送信元メールサーバーIPの正規性を検証</span>
              </div>
            </div>

            {/* DKIM */}
            <div className="detail-info-row">
              <span className="detail-info-label">DKIM:</span>
              <div className="detail-info-value">
                <span className={`auth-text-result ${!isAuthPass(detail.authResult?.dkim?.status) ? 'auth-text-not-pass' : ''}`}>
                  {formatAuthItemText(detail.authResult?.dkim?.status, detail.authResult?.dkim?.domain)}
                </span>
                <span className="detail-info-desc">電子署名による本文・ヘッダー改ざん防止の検証</span>
              </div>
            </div>

            {/* DMARC */}
            <div className="detail-info-row">
              <span className="detail-info-label">DMARC:</span>
              <div className="detail-info-value">
                <span className={`auth-text-result ${!isAuthPass(detail.authResult?.dmarc?.status) ? 'auth-text-not-pass' : ''}`}>
                  {formatDmarcItemText(detail.authResult, getReceivedDate(detail), detail.fromHeader?.domain)}
                </span>
                <span className="detail-info-desc">
                  {isAuthPass(detail.authResult?.dmarc?.status)
                    ? 'FromアドレスとSPF/DKIMの一致（なりすまし防止）を総合検証'
                    : getDmarcStatusExplanation(detail.authResult?.dmarc?.status, getReceivedDate(detail))}
                </span>
              </div>
            </div>

            {/* BIMI (none以外で存在する場合のみ表示) */}
            {shouldShowBimi && detail.authResult?.bimi && (
              <div className="detail-info-row">
                <span className="detail-info-label">BIMI:</span>
                <div className="detail-info-value">
                  <span
                    className={`auth-text-result ${
                      !isAuthPass(detail.authResult.bimi.status) && bimiStatus !== 'declined'
                        ? 'auth-text-not-pass'
                        : ''
                    }`}
                  >
                    {formatAuthItemText(
                      detail.authResult.bimi.status,
                      detail.authResult.bimi.domain || detail.fromHeader?.domain
                    )}
                  </span>
                  <span className="detail-info-desc">DMARC適合ブランドロゴの正当性を検証</span>
                </div>
              </div>
            )}

            {/* ドメイン登録日 (DMARC PASSの場合のみ表示、取得中表示はなし) */}
            {shouldShowDomainAge && !authDomainLoading && (
              <div className="detail-info-row">
                <span className="detail-info-label">ドメイン登録日:</span>
                <div className="detail-info-value">
                  {authDomainInfo?.registrationDate ? (
                    <>
                      <span className={styles.registration}>
                        {formatRegistrationDate(authDomainInfo.registrationDate)}
                        {(authDomainInfo.registrableDomain || authDomainInfo.domain || detail.fromHeader?.domain) &&
                          ` (${toAsciiDomain(authDomainInfo.registrableDomain || authDomainInfo.domain || detail.fromHeader?.domain || '')})`}
                        {authDomainInfo.registrar && ` ${authDomainInfo.registrar}`}
                      </span>
                      {authDomainInfo.isNewlyRegistered && (
                        <span className={`auth-chip chip-fail ${styles.newDomainChip}`}>
                          🚨 新規ドメイン (30日以内)
                        </span>
                      )}
                    </>
                  ) : (
                    <span className={styles.unavailable}>
                      {authDomainInfo?.error || '取得できませんでした'}
                    </span>
                  )}
                </div>
              </div>
            )}
          </>
        )}
      </div>

      {/* 下部: 生ヘッダーエリア */}
      {rawAllHeaders ? (
        <div className={`raw-headers-container ${styles.rawHeaders}`}>
          <div className={`raw-headers-toolbar ${isRawExpanded ? 'expanded' : ''}`}>
            <span className="raw-headers-count">
              全ヘッダー ({rawAllHeaders.split('\n').filter(Boolean).length} 行)
            </span>
            <div className={styles.toolbarActions}>
              <button
                type="button"
                className={`btn-text-link ${styles.link}`}
                onClick={(e) => {
                  e.preventDefault();
                  navigator.clipboard?.writeText(rawAllHeaders || '');
                  const target = e.currentTarget;
                  const original = target.textContent;
                  target.textContent = 'コピーしました';
                  setTimeout(() => {
                    target.textContent = original;
                  }, 2000);
                }}
              >
                コピー
              </button>
              <span className={styles.toggleSlot}>
                <button
                  type="button"
                  className={`btn-text-link ${styles.link}`}
                  aria-expanded={isRawExpanded}
                  aria-label={isRawExpanded ? '全ヘッダーを閉じる' : '全ヘッダーを開く'}
                  onClick={() => setIsRawExpanded((prev) => !prev)}
                  title={isRawExpanded ? '全ヘッダーを閉じる' : '全ヘッダーを開く'}
                >
                  {isRawExpanded ? '閉じる' : '開く'}
                </button>
              </span>
            </div>
          </div>
          {isRawExpanded && (
            <div className="raw-headers-list">
              {parsedHeaderRows.map((entry, idx) => (
                <div key={idx} className="raw-header-row">
                  {entry.name ? (
                    <>
                      <span className="raw-header-name">{entry.name}:</span>
                      {entry.value}
                    </>
                  ) : (
                    entry.value
                  )}
                </div>
              ))}
            </div>
          )}
        </div>
      ) : (
        <div className={`raw-headers-container ${styles.rawHeaders} ${styles.rawHeadersLoading}`}>
          <span>⏳ 生ヘッダー全文を読み込み中...</span>
        </div>
      )}
    </div>
  );
}
