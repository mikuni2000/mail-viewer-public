import { expect, it } from 'vitest';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { QueryClient, QueryClientProvider } from '@tanstack/react-query';
import { loginHistoryQuery } from '../../api/queries';
import type { LoginHistoryGroup } from '../../types/mail';
import { LoginHistoryModal } from './LoginHistoryModal';

const group = (label: string) => ({ label, entries: [] }) as unknown as LoginHistoryGroup;

function open(data: { activeAccount: LoginHistoryGroup | null; appUser: LoginHistoryGroup | null }) {
  const queryClient = new QueryClient({ defaultOptions: { queries: { retry: false, staleTime: Infinity } } });
  queryClient.setQueryData(loginHistoryQuery('a1').queryKey, data as never);
  render(
    <QueryClientProvider client={queryClient}>
      <LoginHistoryModal isOpen onClose={() => {}} activeAccountId="a1" />
    </QueryClientProvider>
  );
}

it('両方の履歴があればタブで切り替える', async () => {
  open({ activeAccount: group('me@example.com'), appUser: group('app-user') });
  expect(screen.getByRole('tabpanel').textContent).toContain('me@example.com');

  await userEvent.click(screen.getByRole('tab', { name: 'アプリログイン' }));
  expect(screen.getByRole('tabpanel').textContent).toContain('app-user');
  await userEvent.keyboard('{ArrowLeft}');
  expect(screen.getByRole('tabpanel').textContent).toContain('me@example.com');
});

it('片方の履歴だけならタブを出さない', () => {
  open({ activeAccount: null, appUser: group('app-user') });
  expect(screen.queryByRole('tab')).toBeNull();
  expect(screen.getByText('app-user')).toBeTruthy();
});
