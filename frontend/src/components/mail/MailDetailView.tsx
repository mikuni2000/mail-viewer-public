import React from 'react';
import { getAuthBgClass } from '../../types/mail';
import type { MailAppController } from '../../hooks/useMailAppController';
import { DetailSenderBox } from './DetailSenderBox';
import { DetailRecipientsBox } from './DetailRecipientsBox';
import { RawHeadersPanel } from './RawHeadersSection';
import { AttachmentList } from './AttachmentList';
import { MailBodyArea } from './MailBodyArea';
import { DetailActionMenu } from './DetailActionBar';

export interface MailDetailViewProps {
  variant: 'pc' | 'mobile';
  controller: MailAppController;
  onHorizontalSwipe?: (direction: 'prev' | 'next') => void;
  onHorizontalSwipeDrag?: (dx: number | null) => void;
}

/**
 * PC版・モバイル版で共通のメール詳細表示領域（ヘッダー・認証詳細・添付・本文・空/エラー状態）。
 */
export function MailDetailView({
  variant,
  controller,
  onHorizontalSwipe,
  onHorizontalSwipeDrag,
}: MailDetailViewProps) {
  const { viewer, compose, appearance } = controller;
  const isMobile = variant === 'mobile';
  const {
    detail,
    detailLoading,
    detailError,
    isSentOrDraft,
    shouldShowDomainAge,
    authDomainLoading,
    authDomainInfo,
    aiAnalysisEnabled,
    aiAnalysisLoading,
    runAiAnalysis,
    hasBothParts,
    currentFormat,
    setBodyFormat,
    showRawHeaders,
    setShowRawHeaders,
    detailScrollRef,
    backToList,
  } = viewer;

  if (!detail && detailLoading) {
    if (isMobile) {
      return (
        <div
          style={{
            padding: '60px 16px',
            textAlign: 'center',
            color: 'var(--text-muted)',
          }}
        >
          <div className="detail-spinner" style={{ margin: '0 auto 12px auto' }} />
          メール本文を読み込み中...
        </div>
      );
    }
    return (
      <div className="empty-state">
        <div className="detail-spinner" style={{ marginBottom: '12px' }} />
        <p>メール詳細を読み込み中...</p>
      </div>
    );
  }

  if (!detail && detailError) {
    if (isMobile) {
      return (
        <div style={{ padding: '24px 16px', color: '#ef4444' }}>
          エラー: {detailError}
          <div style={{ marginTop: '16px' }}>
            <button className="btn btn-outline" onClick={backToList}>
              一覧へ戻る
            </button>
          </div>
        </div>
      );
    }
    return (
      <div className="empty-state">
        <p style={{ color: '#ef4444' }}>エラー: {detailError}</p>
      </div>
    );
  }

  if (!detail) {
    if (isMobile) return null;
    return (
      <div className="empty-state">
        <p>
          {appearance.layoutMode === 'vertical'
            ? '表示するメールを上の一覧から選択してください'
            : '表示するメールを左の一覧から選択してください'}
        </p>
      </div>
    );
  }

  const authBgClass = isSentOrDraft
    ? ''
    : getAuthBgClass(detail.authResult?.dmarc?.status, detail.sentDate);

  return (
    <div
      className={isMobile ? 'mobile-detail-body-wrapper' : 'detail-content'}
      ref={detailScrollRef}
    >
      <div
        className={`${isMobile ? 'mobile-detail-header-card' : 'detail-header'} ${authBgClass}`}
      >
        {isMobile ? (
          <div className="mobile-detail-title-row">
            <h1 className="mobile-detail-title">{detail.subject || '(題名なし)'}</h1>
          </div>
        ) : (
          <div className="detail-subject-row">
            <h2 className="detail-subject">{detail.subject || '(題名なし)'}</h2>
            {appearance.layoutMode !== 'single' && (
              <DetailActionMenu
                detail={detail}
                isCurrentFolderDraft={compose.isCurrentFolderDraft}
                isSentOrDraft={isSentOrDraft}
                currentFormat={currentFormat}
                onCompose={compose.openCompose}
              />
            )}
          </div>
        )}

        <DetailSenderBox
          detail={detail}
          isSentOrDraft={isSentOrDraft}
          shouldShowDomainAge={shouldShowDomainAge}
          authDomainLoading={authDomainLoading}
          authDomainInfo={authDomainInfo}
          isMobile={isMobile}
          aiAnalysisEnabled={aiAnalysisEnabled}
          aiAnalysisLoading={aiAnalysisLoading}
          onAnalyzeWithAi={() => void runAiAnalysis(detail)}
        />

        <DetailRecipientsBox
          detail={detail}
          isSentOrDraft={isSentOrDraft}
          hasBothParts={isMobile ? false : hasBothParts}
          currentFormat={currentFormat}
          onChangeFormat={setBodyFormat}
          showRawHeaders={showRawHeaders}
          onToggleRawHeaders={() => setShowRawHeaders(!showRawHeaders)}
          isMobile={isMobile}
        />

        <RawHeadersPanel
          detail={detail}
          isSentOrDraft={isSentOrDraft}
          shouldShowDomainAge={shouldShowDomainAge}
          authDomainLoading={authDomainLoading}
          authDomainInfo={authDomainInfo}
          showRawHeaders={showRawHeaders}
          isMobile={isMobile}
        />

        <AttachmentList
          uid={detail.uid}
          folder={detail.folder}
          attachments={detail.attachments}
          variant={variant}
        />
      </div>

      <MailBodyArea
        detail={detail}
        detailLoading={detailLoading}
        detailError={detailError}
        currentFormat={currentFormat}
        isSentOrDraft={isSentOrDraft}
        theme={appearance.theme}
        fontSize={appearance.fontSize}
        isMobile={isMobile}
        scrollContainerRef={detailScrollRef}
        onHorizontalSwipe={onHorizontalSwipe}
        onHorizontalSwipeDrag={onHorizontalSwipeDrag}
        onOpenMailto={(data) => compose.openCompose('new', null, data)}
      />
    </div>
  );
}
