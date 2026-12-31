import { describe, expect, it } from 'vitest';
import type { MailDetail } from '../types/mail';
import { buildComposeInitialData } from './composeHelpers';

const detail: MailDetail = {
  uid: 10,
  folder: 'Drafts',
  subject: '見積書',
  from: 'me@example.com',
  to: 'to@example.com',
  sentDate: '2026-12-20T00:00:00Z',
  textBody: '本文',
  htmlBody: '',
  attachments: [{ index: 0, fileName: 'a.pdf', size: 3, contentType: 'application/pdf' }],
  seen: true,
  flagged: false,
  isSpam: false,
  hasOneClickUnsubscribe: false,
  messageId: '<draft@example.com>',
  inReplyTo: '<parent@example.com>',
  references: '<root@example.com> <parent@example.com>',
};
const htmlOnly: MailDetail = {
  ...detail,
  textBody: '',
  htmlBody: '<style>p{color:red}</style><p>1行目<br>2行目</p><div>A&amp;B</div>',
};

describe('buildComposeInitialData', () => {
  it('keeps the thread headers when editing a draft of a reply', () => {
    const data = buildComposeInitialData('draft', detail);
    expect(data.inReplyTo).toBe('<parent@example.com>');
    expect(data.references).toBe('<root@example.com> <parent@example.com>');
    expect(data.notice).toBeUndefined();
  });

  it('converts an HTML-only draft to text and warns that formatting is lost', () => {
    const data = buildComposeInitialData('draft', htmlOnly);
    expect(data.textBody).toBe('1行目\n2行目\nA&B');
    expect(data.notice).toContain('HTML形式');
  });

  it('includes the body of HTML-only mails and the attachments in a forward, and the body in a reply', () => {
    const forward = buildComposeInitialData('forward', htmlOnly);
    expect(forward.textBody).toContain('1行目\n2行目\nA&B');
    expect(forward.sourceAttachments).toEqual({ uid: 10, folder: 'Drafts', items: detail.attachments });
    expect(forward.notice).toContain('テキスト形式で転送');
    expect(buildComposeInitialData('forward', detail).notice).toBeUndefined();
    expect(forward.draftUid).toBeUndefined();
    expect(forward.inReplyTo).toBeUndefined();
    const reply = buildComposeInitialData('reply', htmlOnly);
    expect(reply.textBody).toContain('> 1行目\n> 2行目\n> A&B');
    expect(reply.sourceAttachments).toBeUndefined();
  });
});
