import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { render, screen } from '@testing-library/react';
import {
  DMARC_SUPPORT_DATE,
  setDmarcSupportDate,
  type MailDetail,
  type MailSummary,
} from '../../types/mail';
import { AvatarCheckbox } from '../common/AvatarCheckbox';
import { DetailSenderBox } from './DetailSenderBox';
import { DomainAuthSection } from './DomainAuthSection';

const originalDate = DMARC_SUPPORT_DATE;
beforeEach(() => setDmarcSupportDate('2025/10/01'));
afterEach(() => setDmarcSupportDate(originalDate));

const authProps = {
  isSentOrDraft: false,
  shouldShowDomainAge: false,
  authDomainLoading: false,
  authDomainInfo: null,
};

function renderMail(sentDate: string, receivedDate: string) {
  const mail = { uid: 1, folder: 'INBOX', from: 'a@example.com', to: '', sentDate, receivedDate };
  return render(
    <>
      <AvatarCheckbox
        mail={mail as unknown as MailSummary}
        isChecked={false}
        isSentOrDraft={false}
        onToggleCheck={vi.fn()}
      />
      <DetailSenderBox detail={mail as unknown as MailDetail} {...authProps} />
      <DomainAuthSection detail={mail as unknown as MailDetail} {...authProps} />
    </>
  ).container;
}

describe('DMARC 未検出メールの境界日判定', () => {
  it('Date ヘッダーが境界日より前でも、受信日時が境界日以降なら警告する', () => {
    const container = renderMail('2020/01/01 00:00:00', '2026/12/01 00:00:00');
    expect(container.querySelectorAll('.avatar-warning')).toHaveLength(2);
    expect(container.querySelector('.chip-warning')).not.toBeNull();
  });

  it('境界日より前に受信したメールは警告しない', () => {
    const container = renderMail('2026/12/01 00:00:00', '2020/01/01 00:00:00');
    expect(container.querySelector('.avatar-warning')).toBeNull();
    expect(container.querySelector('.chip-warning')).toBeNull();
    expect(screen.queryByText('⚠️')).toBeNull();
  });
});
