'use client';

import React, { useState, useEffect, useRef } from 'react';
import { MailSummary } from '../types/mail';

export interface UseMobileSwipeAndPullOptions {
  viewMode: 'list' | 'detail';
  selectedUid: number | null;
  emails: MailSummary[];
  emailsLoading: boolean;
  emailsStreaming: boolean;
  currentPage: number;
  hasPrevious: boolean;
  hasNext: boolean;
  listContainerRef: React.RefObject<HTMLDivElement>;
  onOpenEmailDetail: (uid: number) => void;
  onGoToPage: (page: number) => void;
  onRefreshEmails: (clearCache: boolean) => void;
}

export const PULL_REFRESH_THRESHOLD = 52;

/**
 * モバイル版の一覧 Pull-to-Refresh・一覧左右スワイプページ遷移・詳細左右スワイプ前後メール遷移を管理するフック。
 */
export function useMobileSwipeAndPull({
  viewMode,
  selectedUid,
  emails,
  emailsLoading,
  emailsStreaming,
  currentPage,
  hasPrevious,
  hasNext,
  listContainerRef,
  onOpenEmailDetail,
  onGoToPage,
  onRefreshEmails,
}: UseMobileSwipeAndPullOptions) {
  const mobileDetailViewRef = useRef<HTMLDivElement>(null);
  const [slideAnim, setSlideAnim] = useState<'prev' | 'next' | null>(null);

  useEffect(() => {
    if (viewMode !== 'detail') {
      setSlideAnim(null);
    }
  }, [viewMode]);

  const applyDetailSwipeDrag = (dx: number | null) => {
    const el = mobileDetailViewRef.current;
    if (!el) return;
    if (dx === null) {
      if (el.style.transform) {
        el.style.transition = 'transform 0.22s cubic-bezier(0.22, 1, 0.36, 1)';
        el.style.transform = '';
      }
      return;
    }
    const currentIdx = selectedUid !== null ? emails.findIndex((m) => m.uid === selectedUid) : -1;
    const canPrev = currentIdx > 0;
    const canNext = currentIdx !== -1 && currentIdx < emails.length - 1;
    const atBoundary = (dx > 0 && !canPrev) || (dx < 0 && !canNext);
    const offset = atBoundary ? dx * 0.22 : dx;
    el.style.transition = 'none';
    el.style.transform = `translate3d(${offset}px, 0, 0)`;
  };

  const handleDetailSwipe = (direction: 'prev' | 'next') => {
    if (selectedUid === null) {
      applyDetailSwipeDrag(null);
      return;
    }
    const currentIdx = emails.findIndex((m) => m.uid === selectedUid);
    if (currentIdx === -1) {
      applyDetailSwipeDrag(null);
      return;
    }
    if (direction === 'prev' && currentIdx > 0) {
      setSlideAnim('prev');
      onOpenEmailDetail(emails[currentIdx - 1].uid);
    } else if (direction === 'next' && currentIdx < emails.length - 1) {
      setSlideAnim('next');
      onOpenEmailDetail(emails[currentIdx + 1].uid);
    } else {
      applyDetailSwipeDrag(null);
    }
  };

  const [pullDistance, setPullDistance] = useState<number>(0);
  const pullStartYRef = useRef<number | null>(null);
  const isPullingRef = useRef<boolean>(false);
  const [listSlideAnim, setListSlideAnim] = useState<'prev' | 'next' | null>(null);
  const listSwipeTouchRef = useRef<{ x: number; y: number; mode: 'pull' | 'swipe' | null } | null>(null);

  const applyListSwipeDrag = (dx: number | null, immediate: boolean = false) => {
    const el = listContainerRef.current;
    if (!el) return;
    if (dx === null) {
      if (immediate) {
        el.style.transition = '';
        el.style.transform = '';
      } else if (el.style.transform) {
        el.style.transition = 'transform 0.22s cubic-bezier(0.22, 1, 0.36, 1)';
        el.style.transform = '';
      }
      return;
    }
    const atBoundary = (dx > 0 && !hasPrevious) || (dx < 0 && !hasNext);
    const offset = atBoundary ? dx * 0.22 : dx;
    el.style.transition = 'none';
    el.style.transform = `translate3d(${offset}px, 0, 0)`;
  };

  const handleListSwipe = (direction: 'prev' | 'next') => {
    if (emailsLoading || emailsStreaming) {
      applyListSwipeDrag(null);
      return;
    }
    if (direction === 'prev' && hasPrevious) {
      applyListSwipeDrag(null, true);
      setListSlideAnim('prev');
      onGoToPage(currentPage - 1);
    } else if (direction === 'next' && hasNext) {
      applyListSwipeDrag(null, true);
      setListSlideAnim('next');
      onGoToPage(currentPage + 1);
    } else {
      applyListSwipeDrag(null);
    }
  };

  const handleListTouchStart = (e: React.TouchEvent<HTMLDivElement>) => {
    if (e.touches.length !== 1) {
      listSwipeTouchRef.current = null;
      pullStartYRef.current = null;
      isPullingRef.current = false;
      return;
    }
    listSwipeTouchRef.current = {
      x: e.touches[0].clientX,
      y: e.touches[0].clientY,
      mode: null,
    };
    if (
      emailsLoading ||
      emailsStreaming ||
      !listContainerRef.current ||
      listContainerRef.current.scrollTop > 0
    ) {
      pullStartYRef.current = null;
      isPullingRef.current = false;
      return;
    }
    pullStartYRef.current = e.touches[0].clientY;
    isPullingRef.current = true;
  };

  const handleListTouchMove = (e: React.TouchEvent<HTMLDivElement>) => {
    const swipe = listSwipeTouchRef.current;
    if (e.touches.length !== 1) {
      if (swipe?.mode === 'swipe') applyListSwipeDrag(null);
      listSwipeTouchRef.current = null;
      return;
    }

    if (swipe && swipe.mode !== 'pull') {
      const dx = e.touches[0].clientX - swipe.x;
      const dy = e.touches[0].clientY - swipe.y;
      if (swipe.mode === null) {
        if (
          Math.abs(dx) > 10 &&
          Math.abs(dx) > Math.abs(dy) * 1.2 &&
          !emailsLoading &&
          !emailsStreaming
        ) {
          swipe.mode = 'swipe';
          isPullingRef.current = false;
          pullStartYRef.current = null;
          if (pullDistance !== 0) setPullDistance(0);
          applyListSwipeDrag(dx);
          return;
        }
        if (Math.abs(dy) > 25) {
          swipe.mode = 'pull';
        }
      } else if (swipe.mode === 'swipe') {
        applyListSwipeDrag(dx);
        return;
      }
    }

    if (!isPullingRef.current || pullStartYRef.current === null) return;
    if (listContainerRef.current && listContainerRef.current.scrollTop > 0) {
      isPullingRef.current = false;
      pullStartYRef.current = null;
      if (pullDistance !== 0) setPullDistance(0);
      return;
    }
    const dy = e.touches[0].clientY - pullStartYRef.current;
    if (dy <= 0) {
      if (pullDistance !== 0) setPullDistance(0);
      return;
    }
    const nextDist = Math.min(84, Math.round(dy * 0.45));
    setPullDistance(nextDist);
  };

  const handleListTouchEnd = (e: React.TouchEvent<HTMLDivElement>) => {
    const swipe = listSwipeTouchRef.current;
    listSwipeTouchRef.current = null;
    if (swipe && swipe.mode !== 'pull') {
      if (e.changedTouches.length === 1 && !emailsLoading && !emailsStreaming) {
        const dx = e.changedTouches[0].clientX - swipe.x;
        const dy = e.changedTouches[0].clientY - swipe.y;
        const minRatio = swipe.mode === 'swipe' ? 1.2 : 1.5;
        if (Math.abs(dx) >= 60 && Math.abs(dx) >= Math.abs(dy) * minRatio) {
          handleListSwipe(dx > 0 ? 'prev' : 'next');
          return;
        }
      }
      if (swipe.mode === 'swipe') {
        applyListSwipeDrag(null);
        return;
      }
    }

    if (!isPullingRef.current) return;
    const shouldRefresh = pullDistance >= PULL_REFRESH_THRESHOLD;
    isPullingRef.current = false;
    pullStartYRef.current = null;
    setPullDistance(0);
    if (shouldRefresh && !emailsLoading && !emailsStreaming) {
      onRefreshEmails(false);
    }
  };

  const handleListTouchCancel = () => {
    const swipe = listSwipeTouchRef.current;
    listSwipeTouchRef.current = null;
    if (swipe?.mode === 'swipe') {
      applyListSwipeDrag(null);
    }
    isPullingRef.current = false;
    pullStartYRef.current = null;
    if (pullDistance !== 0) setPullDistance(0);
  };

  const detailTouchStartRef = useRef<{ x: number; y: number; dragging: boolean } | null>(null);

  const handleDetailTouchStart = (e: React.TouchEvent<HTMLDivElement>) => {
    if (e.touches.length !== 1) {
      detailTouchStartRef.current = null;
      return;
    }
    detailTouchStartRef.current = {
      x: e.touches[0].clientX,
      y: e.touches[0].clientY,
      dragging: false,
    };
  };

  const handleDetailTouchMove = (e: React.TouchEvent<HTMLDivElement>) => {
    const start = detailTouchStartRef.current;
    if (!start || e.touches.length !== 1) {
      if (start?.dragging) applyDetailSwipeDrag(null);
      detailTouchStartRef.current = null;
      return;
    }
    const dx = e.touches[0].clientX - start.x;
    const dy = e.touches[0].clientY - start.y;
    if (!start.dragging && Math.abs(dy) > 25 && Math.abs(dy) > Math.abs(dx)) {
      detailTouchStartRef.current = null;
      return;
    }
    if (start.dragging || (Math.abs(dx) > 12 && Math.abs(dx) > Math.abs(dy) * 1.3)) {
      start.dragging = true;
      applyDetailSwipeDrag(dx);
    }
  };

  const handleDetailTouchEnd = (e: React.TouchEvent<HTMLDivElement>) => {
    const start = detailTouchStartRef.current;
    detailTouchStartRef.current = null;
    if (!start || e.changedTouches.length !== 1 || selectedUid === null) {
      if (start?.dragging) applyDetailSwipeDrag(null);
      return;
    }
    const dx = e.changedTouches[0].clientX - start.x;
    const dy = e.changedTouches[0].clientY - start.y;
    const minRatio = start.dragging ? 1.2 : 1.5;
    if (Math.abs(dx) < 60 || Math.abs(dx) < Math.abs(dy) * minRatio) {
      if (start.dragging) applyDetailSwipeDrag(null);
      return;
    }

    handleDetailSwipe(dx > 0 ? 'prev' : 'next');
  };

  const handleDetailTouchCancel = () => {
    const start = detailTouchStartRef.current;
    detailTouchStartRef.current = null;
    if (start?.dragging) {
      applyDetailSwipeDrag(null);
    }
  };

  return {
    mobileDetailViewRef,
    slideAnim,
    setSlideAnim,
    pullDistance,
    listSlideAnim,
    setListSlideAnim,
    applyDetailSwipeDrag,
    handleDetailSwipe,
    handleListTouchStart,
    handleListTouchMove,
    handleListTouchEnd,
    handleListTouchCancel,
    handleDetailTouchStart,
    handleDetailTouchMove,
    handleDetailTouchEnd,
    handleDetailTouchCancel,
  };
}
