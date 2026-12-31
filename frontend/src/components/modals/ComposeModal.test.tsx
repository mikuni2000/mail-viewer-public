import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { fireEvent, render, screen, waitFor } from '@testing-library/react';
import { type ComposeInitialData, buildComposeInitialData } from '../../utils/composeHelpers';
import { configureApiSession } from '../../api/client';
import type { MailDetail } from '../../types/mail';
import { ComposeModal } from './ComposeModal';

const draftDetail: MailDetail = {
  uid: 10,
  folder: 'Drafts',
  subject: '見積書',
  from: 'me@example.com',
  to: 'to@example.com',
  sentDate: '2026-12-20T00:00:00Z',
  textBody: '本文',
  htmlBody: '',
  attachments: [
    { index: 0, fileName: 'a.pdf', size: 3, contentType: 'application/pdf' },
    { index: 1, fileName: '資料.txt', size: 3, contentType: 'text/plain' },
  ],
  seen: true,
  flagged: false,
  isSpam: false,
  hasOneClickUnsubscribe: false,
};

const initialData = {
  ...buildComposeInitialData('draft', draftDetail, 'me@example.com'),
  accountId: 'acc-a',
  fromAddress: 'me@example.com',
};

const saveButton = () => screen.getByRole('button', { name: '下書き保存' });
const sendButton = () => screen.getByRole('button', { name: '送信' });

function renderCompose(data: ComposeInitialData) {
  render(
    <ComposeModal
      isOpen
      variant="pc"
      initialData={data}
      onClose={vi.fn()}
      onSent={vi.fn()}
      onDraftSaved={vi.fn()}
    />
  );
}

const renderDraft = () => renderCompose(initialData);

describe('ComposeModal source attachments', () => {
  const fetchSpy = vi.spyOn(globalThis, 'fetch');

  beforeEach(() => {
    fetchSpy.mockReset();
  });

  afterEach(() => {
    configureApiSession({ getActiveAccountId: () => '', onUnauthorized: () => {} });
  });

  it('carries the attachments of the original draft over when saving', async () => {
    fetchSpy.mockImplementation(async (input) =>
      String(input).includes('/attachments/')
        ? new Response('abc', { status: 200 })
        : new Response(JSON.stringify({ success: true, folder: 'Drafts', uid: 11 }), { status: 200 })
    );
    renderDraft();

    expect(saveButton()).toBeDisabled();
    expect(sendButton()).toBeDisabled();
    await waitFor(() => expect(saveButton()).toBeEnabled());

    fireEvent.click(saveButton());
    await waitFor(() => expect(fetchSpy).toHaveBeenCalledTimes(3));
    const body = fetchSpy.mock.calls[2][1]?.body as FormData;
    expect(body.getAll('files').map((f) => (f as File).name)).toEqual(['a.pdf', '資料.txt']);
    await waitFor(() => expect(saveButton()).toBeEnabled());
  });

  it('blocks saving and sending until failed attachments are loaded by retrying', async () => {
    fetchSpy.mockImplementation(async () => new Response('', { status: 500 }));
    renderDraft();

    const retry = await screen.findByRole('button', { name: '再試行' });
    expect(saveButton()).toBeDisabled();
    expect(sendButton()).toBeDisabled();

    fetchSpy.mockImplementation(async () => new Response('abc', { status: 200 }));
    fireEvent.click(retry);
    await waitFor(() => expect(saveButton()).toBeEnabled());
    expect(sendButton()).toBeEnabled();
    expect(screen.getByTitle('a.pdf')).toBeInTheDocument();
  });

  it('forwards the original attachments, and can go on without them when loading fails', async () => {
    fetchSpy.mockImplementation(async () => new Response('', { status: 500 }));
    renderCompose({ ...buildComposeInitialData('forward', draftDetail), to: ['x@example.com'], accountId: 'acc-a' });
    fireEvent.click(await screen.findByRole('button', { name: '再試行' }));
    await waitFor(() => expect(fetchSpy).toHaveBeenCalledTimes(2));
    expect(sendButton()).toBeDisabled();

    fetchSpy.mockImplementation(async (input) =>
      String(input).includes('/attachments/')
        ? new Response('abc', { status: 200 })
        : new Response(JSON.stringify({ success: true }), { status: 200 })
    );
    fireEvent.click(await screen.findByRole('button', { name: '再試行' }));
    await waitFor(() => expect(sendButton()).toBeEnabled());
    fireEvent.click(sendButton());
    await waitFor(() => expect(fetchSpy).toHaveBeenCalledTimes(5));
    const body = fetchSpy.mock.calls[4][1]?.body as FormData;
    expect(body.getAll('files').map((f) => (f as File).name)).toEqual(['a.pdf', '資料.txt']);
    await waitFor(() => expect(sendButton()).toBeEnabled());
  });

  it('lets a forward continue without attachments only when the user chooses to', async () => {
    fetchSpy.mockImplementation(async () => new Response('', { status: 500 }));
    renderCompose(buildComposeInitialData('forward', draftDetail));
    fireEvent.click(await screen.findByRole('button', { name: '添付せずに続ける' }));
    expect(sendButton()).toBeEnabled();
  });

  it('uses the account that started composing even after another account becomes active', async () => {
    configureApiSession({ getActiveAccountId: () => 'acc-b', onUnauthorized: () => {} });
    fetchSpy.mockImplementation(async (input) =>
      String(input).includes('/attachments/')
        ? new Response('abc', { status: 200 })
        : new Response(JSON.stringify({ success: true, folder: 'Drafts', uid: 11 }), { status: 200 })
    );
    renderDraft();
    expect(screen.getByTitle('送信元: me@example.com')).toBeInTheDocument();
    await waitFor(() => expect(saveButton()).toBeEnabled());

    fireEvent.click(saveButton());
    await waitFor(() => expect(fetchSpy).toHaveBeenCalledTimes(3));
    await waitFor(() => expect(sendButton()).toBeEnabled());
    fireEvent.click(sendButton());
    await waitFor(() => expect(fetchSpy).toHaveBeenCalledTimes(4));

    expect(String(fetchSpy.mock.calls[3][0])).toContain('/api/messages/send');
    expect(fetchSpy.mock.calls.map(([, init]) => new Headers(init?.headers).get('X-Account-Id'))).toEqual(
      Array(4).fill('acc-a')
    );
    await waitFor(() => expect(sendButton()).toBeEnabled());
  });
});

describe('ComposeModal address input', () => {
  it('ignores Enter while an IME conversion is in progress', () => {
    renderCompose(buildComposeInitialData('new'));
    const input = screen.getByPlaceholderText('example@domain.com');
    fireEvent.change(input, { target: { value: '山田 <yamada@example.com>' } });

    fireEvent.keyDown(input, { key: 'Enter', isComposing: true });
    fireEvent.keyDown(input, { key: 'Enter', keyCode: 229 });
    expect(input).toHaveValue('山田 <yamada@example.com>');

    fireEvent.keyDown(input, { key: 'Enter', keyCode: 13 });
    expect(input).toHaveValue('');
    expect(screen.getByText('山田 <yamada@example.com>')).toBeInTheDocument();
  });
});
