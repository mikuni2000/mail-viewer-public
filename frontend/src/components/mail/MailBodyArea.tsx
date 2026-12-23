'use client';

import React, { useState, useEffect } from 'react';
import { MailDetail, isBeforeDmarcSupport, isSpamFolder } from '../../types/mail';
import { renderTextAsHtml } from '../../utils/textLinks';
import { useMailIframe } from '../../hooks/useMailIframe';
import { ThemeMode, FontSize } from '../../hooks/useAppearance';
import { LinkConfirmModal, MailtoComposeData } from '../modals/LinkConfirmModal';

export interface MailBodyAreaProps {
  detail: MailDetail;
  detailLoading: boolean;
  detailError: string;
  currentFormat: 'html' | 'text';
  isSentOrDraft: boolean;
  theme: ThemeMode;
  fontSize?: FontSize;
  isMobile?: boolean;
  scrollContainerRef: React.RefObject<HTMLElement | null>;
  onHorizontalSwipe?: (direction: 'prev' | 'next') => void;
  onHorizontalSwipeDrag?: (dx: number | null) => void;
  onOpenMailto?: (data: MailtoComposeData) => void;
}

export function MailBodyArea({
  detail,
  detailLoading,
  detailError,
  currentFormat,
  isSentOrDraft,
  theme,
  fontSize = 'medium',
  isMobile = false,
  scrollContainerRef,
  onHorizontalSwipe,
  onHorizontalSwipeDrag,
  onOpenMailto,
}: MailBodyAreaProps) {
  const [confirmModalUrl, setConfirmModalUrl] = useState<string | null>(null);
  const [unblockedImages, setUnblockedImages] = useState<boolean>(false);
  const [iframeLoaded, setIframeLoaded] = useState<boolean>(false);

  // 表示対象メールが切り替わったら確認モーダルを閉じ、画像一時表示状態を初期ブロックにリセット
  useEffect(() => {
    setConfirmModalUrl(null);
    setUnblockedImages(false);
  }, [detail.folder, detail.uid]);

  const iframeKey = `${detail.folder}-${detail.uid}-${currentFormat}-${theme}-${fontSize}-${unblockedImages ? 'unblocked' : 'blocked'}`;

  // iframe の再描画が必要な条件が変わったら描画完了フラグをリセット
  useEffect(() => {
    setIframeLoaded(false);
  }, [iframeKey]);

  const mobileHtmlFontConfig =
    isMobile && currentFormat === 'html'
      ? fontSize === 'small'
        ? { targetScale: 1.15, maxFactor: 1.4 }
        : fontSize === 'large'
          ? { targetScale: 1.6, maxFactor: 2.4 }
          : { targetScale: 1.35, maxFactor: 2.0 }
      : undefined;

  const { iframeRef, handleIframeLoad } = useMailIframe(
    scrollContainerRef,
    (url) => {
      setConfirmModalUrl(url);
    },
    onHorizontalSwipe,
    detailLoading || detailError ? undefined : iframeKey,
    () => setIframeLoaded(true),
    onHorizontalSwipeDrag,
    mobileHtmlFontConfig
  );

  const isSpam = detail.isSpam ?? (detail.role === 'JUNK' || isSpamFolder(detail.folder, detail.role));
  const isDmarcPass = detail.authResult?.dmarc?.status?.toLowerCase() === 'pass';
  const shouldBlockExternalImages = isSpam || (!isSentOrDraft && !isDmarcPass);
  const isSpamBlocked = shouldBlockExternalImages && !unblockedImages;

  // 初期ブロック状態では外部リソース（画像、CSS、フォント等）の通信をブラウザCSPで遮断し、インライン画像（data:, cid:）のみ許可
  const cspDirective = isSpamBlocked
    ? "default-src 'none'; script-src 'none'; object-src 'none'; frame-src 'none'; connect-src 'none'; media-src 'none'; img-src data: cid:; style-src 'unsafe-inline'; font-src data:;"
    : "script-src 'none'; object-src 'none'; frame-src 'none'; connect-src 'none';";

  // 外部リソースブロック時のみ、未取得の外部画像・メディア要素の崩れを防止（インライン画像は表示）
  const spamImageBlockingStyle = isSpamBlocked
    ? `
              img:not([src^="data:" i]):not([src^="cid:" i]), picture, svg image, video, audio, figure, input[type="image"]:not([src^="data:" i]):not([src^="cid:" i]) {
                  display: none !important;
              }
    `
    : '';

  const textCspDirective =
    "default-src 'none'; script-src 'none'; object-src 'none'; frame-src 'none'; connect-src 'none'; img-src 'none'; style-src 'unsafe-inline';";

  const htmlBodyFontSize =
    fontSize === 'small' ? '14px' : fontSize === 'large' ? '18px' : '16px';

  const linkColors = (() => {
    switch (theme) {
      case 'light-orange':
        return { text: '#ea580c', hover: '#c2410c', html: '#ea580c' };
      case 'light-gray':
        return { text: '#4b5563', hover: '#374151', html: '#4b5563' };
      case 'dark':
        return { text: '#60a5fa', hover: '#93c5fd', html: '#2563eb' };
      case 'light-blue':
      default:
        return { text: '#2563eb', hover: '#1d4ed8', html: '#2563eb' };
    }
  })();

  const safeIframeDoc =
    currentFormat === 'html'
      ? detail.htmlBody
        ? `
      <!DOCTYPE html>
      <html>
      <head>
          <meta charset="utf-8">
          <meta name="color-scheme" content="light">
          <meta http-equiv="Content-Security-Policy" content="${cspDirective}">
          <base href="/" target="_blank">
          <style>
              :root { color-scheme: light; }
              html, body {
                  margin: 0;
                  padding: 0;
                  background-color: #ffffff;
                  overflow: hidden;
                  height: auto !important;
                  min-height: 0 !important;
                  ${isMobile ? 'touch-action: pan-x pan-y pinch-zoom;' : ''}
              }
              body {
                  padding: ${isMobile ? '12px' : '16px'};
                  box-sizing: border-box;
                  word-break: break-word;
                  font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
                  font-size: ${htmlBodyFontSize};
                  ${isMobile ? 'line-height: 1.6;' : ''}
                  color: #111827;
              }
              img { max-width: 100%; height: auto; }
              pre {
                  white-space: pre-wrap;
                  overflow-wrap: anywhere;
                  word-break: break-word;
                  max-width: 100%;
                  box-sizing: border-box;
                  font-size: inherit;
                  line-height: inherit;
              }
              a { color: ${linkColors.html}; cursor: pointer; overflow-wrap: anywhere; }
              a:hover { color: ${linkColors.hover}; }
              ${spamImageBlockingStyle}
          </style>
      </head>
      <body>
          ${detail.htmlBody}
          <style>
              html, body {
                  height: auto !important;
                  min-height: 0 !important;
                  max-height: none !important;
              }
              body {
                  overflow-y: visible !important;
              }
          </style>
      </body>
      </html>
    `
        : ''
      : `
      <!DOCTYPE html>
      <html>
      <head>
          <meta charset="utf-8">
          <meta name="color-scheme" content="${theme === 'dark' ? 'dark' : 'light'}">
          <meta http-equiv="Content-Security-Policy" content="${textCspDirective}">
          <base href="/" target="_blank">
          <style>
              :root { color-scheme: ${theme === 'dark' ? 'dark' : 'light'}; }
              html, body {
                  margin: 0;
                  padding: 0;
                  background-color: ${theme === 'dark' ? '#1e293b' : '#ffffff'};
                  overflow-x: hidden;
                  ${isMobile ? 'overflow-y: hidden;' : ''}
                  height: auto !important;
                  min-height: 0 !important;
                  ${isMobile ? 'touch-action: pan-x pan-y pinch-zoom;' : ''}
              }
              body {
                  padding: ${isMobile ? '16px' : '20px 24px'};
                  box-sizing: border-box;
                  font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, "Helvetica Neue", Arial, "Noto Sans JP", sans-serif;
                  font-size: ${
                    isMobile
                      ? fontSize === 'small'
                        ? '14.5px'
                        : fontSize === 'large'
                          ? '18px'
                          : '16px'
                      : fontSize === 'small'
                        ? '13.5px'
                        : fontSize === 'large'
                          ? '17px'
                          : '15px'
                  };
                  line-height: 1.6;
                  color: ${theme === 'dark' ? '#f8fafc' : '#1e293b'};
              }
              pre {
                  margin: 0;
                  white-space: pre-wrap;
                  word-break: break-word;
                  font-family: inherit;
                  font-size: inherit;
                  line-height: inherit;
              }
              a {
                  color: ${linkColors.text};
                  text-decoration: underline;
                  word-break: break-all;
                  cursor: pointer;
              }
              a:hover {
                  color: ${linkColors.hover};
              }
          </style>
      </head>
      <body>
          <pre>${renderTextAsHtml(detail.textBody)}</pre>
      </body>
      </html>
    `;

  const containerClass = isMobile ? 'mobile-body-container' : 'detail-body';
  const loadingClass = isMobile ? 'mobile-body-loading' : 'detail-body-loading';
  const frameClass = isMobile ? 'mobile-body-frame' : 'body-frame';
  const activeCsp = currentFormat === 'html' ? cspDirective : textCspDirective;

  const linkAuthStatus =
    isSentOrDraft ||
    (isBeforeDmarcSupport(detail.sentDate) &&
      (!detail.authResult?.dmarc?.status ||
        detail.authResult.dmarc.status.toLowerCase() === 'none'))
      ? null
      : detail.authResult?.dmarc?.status?.toUpperCase() ||
        detail.authResult?.overallStatus ||
        null;

  return (
    <div className={containerClass}>
      {detailLoading ? (
        <div className={loadingClass}>
          <div className="detail-spinner" />
          <p>メール本文を読み込み中...</p>
        </div>
      ) : detailError ? (
        <div className={loadingClass} style={{ color: '#ef4444' }}>
          <p>本文の取得に失敗しました: {detailError}</p>
        </div>
      ) : (
        <>
          {currentFormat === 'html' && shouldBlockExternalImages && !unblockedImages && (
            <div className="spam-image-notice">
              <div className="spam-image-notice-message">
                <span className="spam-image-notice-icon" aria-hidden="true">⚠️</span>
                <span>
                  {isSpam
                    ? '迷惑メールフォルダーのため、安全上画像の表示を制限しています。'
                    : 'DMARC 認証が確認できないため、安全上画像の表示を制限しています。'}
                </span>
              </div>
              <button
                type="button"
                className="btn-show-spam-images"
                onClick={() => setUnblockedImages(true)}
                title="このメールに限り外部リソースを読み込んで画像を表示します"
              >
                画像を一時表示
              </button>
            </div>
          )}
          {currentFormat === 'html' && shouldBlockExternalImages && unblockedImages && (
            <div className="spam-image-notice spam-image-notice-unblocked">
              <div className="spam-image-notice-message">
                <span className="spam-image-notice-icon" aria-hidden="true">ℹ️</span>
                <span>外部画像を一時表示しています。</span>
              </div>
              <button
                type="button"
                className="btn-show-spam-images btn-reblock-spam-images"
                onClick={() => setUnblockedImages(false)}
                title="外部画像の読み込みを再度制限します"
              >
                画像を非表示に戻す
              </button>
            </div>
          )}
          {!iframeLoaded && (
            <div className={loadingClass}>
              <div className="detail-spinner" />
              <p>メール本文を描画中...</p>
            </div>
          )}
          <iframe
            key={iframeKey}
            ref={iframeRef}
            className={frameClass}
            style={{ opacity: 0 }}
            srcDoc={safeIframeDoc}
            sandbox="allow-same-origin"
            {...({ csp: activeCsp } as React.HTMLAttributes<HTMLIFrameElement>)}
            scrolling="no"
            onLoad={() => {
              handleIframeLoad();
              setIframeLoaded(true);
            }}
          />
        </>
      )}

      {/* 外部Webサイトへの移動確認モーダル */}
      <LinkConfirmModal
        url={confirmModalUrl}
        authStatus={linkAuthStatus}
        isSentOrDraft={isSentOrDraft}
        bimiLogoUrl={!isSentOrDraft ? detail.bimiLogoUrl : null}
        onClose={() => setConfirmModalUrl(null)}
        onOpenMailto={onOpenMailto}
      />
    </div>
  );
}
