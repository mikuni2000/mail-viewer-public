import { expect, it, vi } from 'vitest';
import { fireEvent, render, screen } from '@testing-library/react';
import { SearchPanel } from './SearchPanel';

it('searches on Enter, but not while an IME conversion is in progress', () => {
  const onSearchSubmit = vi.fn();
  render(
    <SearchPanel
      idPrefix="test"
      showSearchPanel
      activeQuery=""
      activeSince="3m"
      activeOffset={0}
      searchQueryInput="請求書"
      searchSinceInput="3m"
      searchTargetInput="header"
      emailsLoading={false}
      onSearchQueryChange={vi.fn()}
      onSearchSinceChange={vi.fn()}
      onSearchTargetChange={vi.fn()}
      onSearchSubmit={onSearchSubmit}
      onSearchClear={vi.fn()}
      onPeriodPrev={vi.fn()}
      onPeriodNext={vi.fn()}
    />
  );
  const input = screen.getByDisplayValue('請求書');

  fireEvent.keyDown(input, { key: 'Enter', isComposing: true });
  fireEvent.keyDown(input, { key: 'Enter', keyCode: 229 });
  expect(onSearchSubmit).not.toHaveBeenCalled();

  fireEvent.keyDown(input, { key: 'Enter', keyCode: 13 });
  expect(onSearchSubmit).toHaveBeenCalledOnce();
});
