import { describe, expect, it, vi } from 'vitest';
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { Toast } from './Toast';

describe('Toast', () => {
  it('renders message with status role and invokes onClose when close button is clicked', async () => {
    const user = userEvent.setup();
    const onClose = vi.fn();

    render(<Toast message="保存しました" type="success" duration={0} onClose={onClose} />);

    const status = screen.getByRole('status');
    expect(status).toHaveTextContent('保存しました');
    expect(status).toHaveTextContent('✓');

    await user.click(screen.getByRole('button', { name: '閉じる' }));
    expect(onClose).toHaveBeenCalledTimes(1);
  });

  it('auto-closes after the configured duration', () => {
    vi.useFakeTimers();
    try {
      const onClose = vi.fn();
      render(<Toast message="通知" duration={2000} onClose={onClose} />);

      vi.advanceTimersByTime(1999);
      expect(onClose).not.toHaveBeenCalled();

      vi.advanceTimersByTime(1);
      expect(onClose).toHaveBeenCalledTimes(1);
    } finally {
      vi.useRealTimers();
    }
  });
});
