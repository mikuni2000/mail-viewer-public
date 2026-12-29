import React, { useState, useRef, useCallback } from 'react';
import { MailSummary } from '../types/mail';

// キー操作で選択したメールの本文取得ディレイ時間（ミリ秒）
// キーを押し続けて移動する間に、通過したメールを取得・既読化しないための待ち時間
const KEY_DETAIL_FETCH_DELAY_MS = 200;

export interface UseMailSelectionOptions {
  emails: MailSummary[];
  emailsRef: React.RefObject<MailSummary[]>;
  selectedUidRef: React.RefObject<number | null>;
  setSelectedUid: React.Dispatch<React.SetStateAction<number | null>>;
  currentFolder: string;
  selectEmail: (
    uid: number,
    folder?: string,
    replaceHistory?: boolean,
    detailFetchDelayMs?: number
  ) => void;
}

export function useMailSelection({
  emails,
  emailsRef,
  selectedUidRef,
  setSelectedUid,
  currentFolder,
  selectEmail,
}: UseMailSelectionOptions) {
  // チェックボックス選択状態 (UIDのSet)
  const [checkedUids, setCheckedUids] = useState<Set<number>>(new Set());
  // メール一覧の右クリックコンテキストメニュー座標
  const [contextMenuPos, setContextMenuPos] = useState<{ x: number; y: number } | null>(null);
  const selectionAnchorUidRef = useRef<number | null>(null);

  const clearCheckedUids = useCallback(() => {
    setCheckedUids(new Set());
  }, []);

  function handleMailClick(uid: number, e?: React.MouseEvent) {
    if (e?.shiftKey) {
      e.preventDefault();
      const list = emailsRef.current;
      const anchorUid = selectionAnchorUidRef.current ?? selectedUidRef.current ?? uid;
      const anchorIdx = list.findIndex((m) => m.uid === anchorUid);
      const targetIdx = list.findIndex((m) => m.uid === uid);
      if (anchorIdx !== -1 && targetIdx !== -1) {
        const start = Math.min(anchorIdx, targetIdx);
        const end = Math.max(anchorIdx, targetIdx);
        setCheckedUids(new Set(list.slice(start, end + 1).map((m) => m.uid)));
      } else {
        setCheckedUids(new Set([uid]));
      }
      selectedUidRef.current = uid;
      setSelectedUid(uid);
      return;
    }

    if (e?.ctrlKey || e?.metaKey) {
      e.preventDefault();
      setCheckedUids((prev) => {
        const next = new Set(prev);
        if (next.has(uid)) {
          next.delete(uid);
        } else {
          next.add(uid);
        }
        return next;
      });
      selectionAnchorUidRef.current = uid;
      selectedUidRef.current = uid;
      setSelectedUid(uid);
      return;
    }

    selectionAnchorUidRef.current = uid;
    selectEmail(uid);
  }

  function handleListArrowKey(direction: 'up' | 'down', shiftKey: boolean, step: number = 1) {
    const list = emailsRef.current;
    if (list.length === 0) return;

    const currentUid = selectedUidRef.current;
    const currentIdx = currentUid != null ? list.findIndex((m) => m.uid === currentUid) : -1;
    const nextIdx =
      currentIdx === -1
        ? direction === 'down'
          ? 0
          : list.length - 1
        : direction === 'down'
          ? Math.min(list.length - 1, currentIdx + step)
          : Math.max(0, currentIdx - step);

    const nextUid = list[nextIdx].uid;
    if (shiftKey) {
      const anchorUid = selectionAnchorUidRef.current ?? currentUid ?? nextUid;
      if (selectionAnchorUidRef.current == null) {
        selectionAnchorUidRef.current = anchorUid;
      }
      const anchorIdx = list.findIndex((m) => m.uid === anchorUid);
      if (anchorIdx !== -1) {
        const start = Math.min(anchorIdx, nextIdx);
        const end = Math.max(anchorIdx, nextIdx);
        setCheckedUids(new Set(list.slice(start, end + 1).map((m) => m.uid)));
      } else {
        setCheckedUids(new Set([nextUid]));
      }
      selectedUidRef.current = nextUid;
      setSelectedUid(nextUid);
    } else {
      selectionAnchorUidRef.current = nextUid;
      selectEmail(nextUid, currentFolder, false, KEY_DETAIL_FETCH_DELAY_MS);
    }

    if (typeof document !== 'undefined') {
      const row = document.querySelector(`[data-mail-uid="${nextUid}"]`);
      if (row && typeof row.scrollIntoView === 'function') {
        row.scrollIntoView({ block: 'nearest' });
      }
    }
  }

  function toggleCheck(uid: number, e: React.MouseEvent) {
    e.stopPropagation();
    setContextMenuPos(null);
    setCheckedUids((prev) => {
      const next = new Set(prev);
      if (next.has(uid)) {
        next.delete(uid);
      } else {
        next.add(uid);
      }
      return next;
    });
  }

  function handleMailContextMenu(uid: number, e: React.MouseEvent) {
    e.preventDefault();
    e.stopPropagation();
    setCheckedUids((prev) => {
      if (prev.has(uid)) {
        return prev;
      }
      return new Set([uid]);
    });
    setContextMenuPos({ x: e.clientX, y: e.clientY });
  }

  function closeContextMenu() {
    setContextMenuPos(null);
  }

  function handleSelectAll() {
    setContextMenuPos(null);
    if (checkedUids.size === emails.length && emails.length > 0) {
      setCheckedUids(new Set());
    } else {
      setCheckedUids(new Set(emails.map((m) => m.uid)));
    }
  }

  const isAllChecked = emails.length > 0 && checkedUids.size === emails.length;
  const isPartiallyChecked = checkedUids.size > 0 && checkedUids.size < emails.length;

  return {
    checkedUids,
    setCheckedUids,
    contextMenuPos,
    setContextMenuPos,
    isAllChecked,
    isPartiallyChecked,
    clearCheckedUids,
    handleMailClick,
    handleListArrowKey,
    toggleCheck,
    handleMailContextMenu,
    closeContextMenu,
    handleSelectAll,
  };
}
