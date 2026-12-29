import React, { useCallback, useEffect, useRef, useState } from 'react';

export interface SortRuleDragState {
  fromIndex: number;
  dropIndex: number;
  clientX: number;
  clientY: number;
}

interface UseSortRuleDragOptions {
  rulesCount: number;
  onReorder: (fromIndex: number, toIndex: number) => void;
}

export function useSortRuleDrag({ rulesCount, onReorder }: UseSortRuleDragOptions) {
  const rulesScrollRef = useRef<HTMLDivElement>(null);
  const ruleCardRefs = useRef<Map<number, HTMLDivElement>>(new Map());
  const rulesCountRef = useRef(rulesCount);
  rulesCountRef.current = rulesCount;
  const onReorderRef = useRef(onReorder);
  onReorderRef.current = onReorder;

  const [dragState, setDragState] = useState<SortRuleDragState | null>(null);
  const dragMetaRef = useRef<{
    pointerId: number;
    fromIndex: number;
    lastClientX: number;
    lastClientY: number;
    rafId: number | null;
    prevUserSelect: string;
    cleanupListeners: (() => void) | null;
  } | null>(null);

  const stopRuleDrag = useCallback(() => {
    const meta = dragMetaRef.current;
    if (!meta) return;
    if (meta.rafId !== null) {
      cancelAnimationFrame(meta.rafId);
    }
    meta.cleanupListeners?.();
    document.body.style.userSelect = meta.prevUserSelect;
    dragMetaRef.current = null;
    setDragState(null);
  }, []);

  const computeDropIndex = useCallback((clientY: number): number => {
    const len = rulesCountRef.current;
    for (let i = 0; i < len; i++) {
      const el = ruleCardRefs.current.get(i);
      if (!el) continue;
      const rect = el.getBoundingClientRect();
      if (clientY < rect.top + rect.height / 2) {
        return i;
      }
    }
    return len;
  }, []);

  const startRuleDrag = useCallback(
    (e: React.PointerEvent<HTMLButtonElement>, fromIndex: number) => {
      if (rulesCountRef.current <= 1) return;
      if (e.pointerType === 'mouse' && e.button !== 0) return;
      e.preventDefault();
      e.stopPropagation();
      stopRuleDrag();

      const pointerId = e.pointerId;
      const prevUserSelect = document.body.style.userSelect;
      document.body.style.userSelect = 'none';

      const initialDropIndex = computeDropIndex(e.clientY);
      setDragState({
        fromIndex,
        dropIndex: initialDropIndex,
        clientX: e.clientX,
        clientY: e.clientY,
      });

      const handlePointerMove = (ev: PointerEvent) => {
        const meta = dragMetaRef.current;
        if (!meta || ev.pointerId !== meta.pointerId) return;
        meta.lastClientX = ev.clientX;
        meta.lastClientY = ev.clientY;
        const dropIndex = computeDropIndex(ev.clientY);
        setDragState((prev) =>
          prev
            ? {
                ...prev,
                dropIndex,
                clientX: ev.clientX,
                clientY: ev.clientY,
              }
            : prev
        );
      };

      const finishDrag = (ev: PointerEvent, commit: boolean) => {
        const meta = dragMetaRef.current;
        if (!meta || ev.pointerId !== meta.pointerId) return;
        const finalDropIndex = computeDropIndex(ev.clientY);
        stopRuleDrag();
        if (!commit) return;
        const toIndex = finalDropIndex > fromIndex ? finalDropIndex - 1 : finalDropIndex;
        if (toIndex !== fromIndex && toIndex >= 0 && toIndex < rulesCountRef.current) {
          onReorderRef.current(fromIndex, toIndex);
        }
      };

      const handlePointerUp = (ev: PointerEvent) => finishDrag(ev, true);
      const handlePointerCancel = (ev: PointerEvent) => finishDrag(ev, false);

      window.addEventListener('pointermove', handlePointerMove, { passive: true });
      window.addEventListener('pointerup', handlePointerUp);
      window.addEventListener('pointercancel', handlePointerCancel);

      const autoScrollLoop = () => {
        const meta = dragMetaRef.current;
        if (!meta) return;
        const container = rulesScrollRef.current;
        if (container) {
          const rect = container.getBoundingClientRect();
          const edgeThreshold = 48;
          const maxStep = 12;
          let delta = 0;
          if (meta.lastClientY < rect.top + edgeThreshold) {
            const ratio = Math.min(1, (rect.top + edgeThreshold - meta.lastClientY) / edgeThreshold);
            delta = -Math.ceil(ratio * maxStep);
          } else if (meta.lastClientY > rect.bottom - edgeThreshold) {
            const ratio = Math.min(1, (meta.lastClientY - (rect.bottom - edgeThreshold)) / edgeThreshold);
            delta = Math.ceil(ratio * maxStep);
          }
          if (delta !== 0) {
            const prevTop = container.scrollTop;
            container.scrollTop += delta;
            if (container.scrollTop !== prevTop) {
              const nextDrop = computeDropIndex(meta.lastClientY);
              setDragState((prev) => (prev ? { ...prev, dropIndex: nextDrop } : prev));
            }
          }
        }
        meta.rafId = requestAnimationFrame(autoScrollLoop);
      };

      dragMetaRef.current = {
        pointerId,
        fromIndex,
        lastClientX: e.clientX,
        lastClientY: e.clientY,
        rafId: requestAnimationFrame(autoScrollLoop),
        prevUserSelect,
        cleanupListeners: () => {
          window.removeEventListener('pointermove', handlePointerMove);
          window.removeEventListener('pointerup', handlePointerUp);
          window.removeEventListener('pointercancel', handlePointerCancel);
        },
      };
    },
    [computeDropIndex, stopRuleDrag]
  );

  useEffect(() => {
    return () => {
      stopRuleDrag();
    };
  }, [stopRuleDrag]);

  return {
    rulesScrollRef,
    ruleCardRefs,
    dragState,
    startRuleDrag,
    stopRuleDrag,
  };
}
