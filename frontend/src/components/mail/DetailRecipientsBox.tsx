'use client';

import React from 'react';
import { getMailDateDisplay, MailDetail } from '../../types/mail';
import { DetailDateActions } from './RawHeadersSection';

export interface DetailRecipientsBoxProps {
  detail: MailDetail;
  isSentOrDraft: boolean;
  hasBothParts: boolean;
  currentFormat: 'html' | 'text';
  onChangeFormat: (format: 'html' | 'text') => void;
  showRawHeaders: boolean;
  onToggleRawHeaders: () => void;
  isMobile?: boolean;
}

/**
 * メール詳細画面の宛先・返信先・Cc・Bcc・日時・表示切替行（PC版・モバイル版共通）。
 */
export function DetailRecipientsBox({
  detail,
  isSentOrDraft,
  hasBothParts,
  currentFormat,
  onChangeFormat,
  showRawHeaders,
  onToggleRawHeaders,
  isMobile = false,
}: DetailRecipientsBoxProps) {
  const dateInfo = getMailDateDisplay(
    isSentOrDraft,
    detail.sentDate,
    detail.receivedDate,
    detail.internalDate
  );

  return (
    <div className="detail-recipients-box">
      {detail.replyTo && (
        <div className="detail-recipient-row">
          <strong className="detail-recipient-label">返信先:</strong>
          <span className="detail-recipient-val">{detail.replyTo}</span>
        </div>
      )}
      {!isSentOrDraft && (
        <div className="detail-recipient-row">
          <strong className="detail-recipient-label">宛先:</strong>
          <span className="detail-recipient-val">
            {detail.to && detail.to !== '(不明)' ? detail.to : '(未指定)'}
          </span>
        </div>
      )}
      {detail.cc && (
        <div className="detail-recipient-row">
          <strong className="detail-recipient-label">Cc:</strong>
          <span className="detail-recipient-val">{detail.cc}</span>
        </div>
      )}
      {detail.bcc && (
        <div className="detail-recipient-row">
          <strong className="detail-recipient-label">Bcc:</strong>
          <span className="detail-recipient-val">{detail.bcc}</span>
        </div>
      )}

      {/* 受信日時または作成日時＆アクション行 */}
      <div className={isMobile ? 'detail-date-row mobile-date-actions-row' : 'detail-date-row'}>
        <div className="detail-date-text">
          <strong className="detail-recipient-label">{dateInfo.label}</strong>
          <span className="detail-recipient-val">{dateInfo.formattedMainDate}</span>
        </div>
        <DetailDateActions
          hasBothParts={isMobile ? false : hasBothParts}
          currentFormat={currentFormat}
          onChangeFormat={onChangeFormat}
          hasRawHeaders={Boolean(detail.rawAllHeaders || detail.authResult || detail.fromHeader)}
          showRawHeaders={showRawHeaders}
          onToggleRawHeaders={onToggleRawHeaders}
        />
      </div>
    </div>
  );
}
