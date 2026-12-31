import { useEffect } from 'react';

/**
 * モーダルオーバーレイ内でのホイールイベントが背後のメイン画面へ伝播するのを防ぐフック。
 * モーダル内のスクロール可能要素が進行方向にまだスクロールできる場合のみ通過させ、
 * 端に到達している場合やスクロール可能要素がない場合は preventDefault() で遮断する。
 */
export function useModalWheelLock(root: HTMLElement | null): void {
  useEffect(() => {
    if (!root) return;

    const handleWheel = (e: WheelEvent) => {
      if (e.ctrlKey) return;

      const deltaY = e.deltaY;
      const deltaX = e.deltaX;
      let node = e.target instanceof Element ? e.target : null;

      while (node && node !== root) {
        const style = window.getComputedStyle(node);
        const canScrollY =
          (style.overflowY === 'auto' ||
            style.overflowY === 'scroll' ||
            node.tagName === 'TEXTAREA') &&
          node.scrollHeight > node.clientHeight + 1;

        if (canScrollY && deltaY !== 0) {
          const atTop = node.scrollTop <= 0;
          const atBottom = node.scrollTop + node.clientHeight >= node.scrollHeight - 1;
          if ((deltaY < 0 && !atTop) || (deltaY > 0 && !atBottom)) {
            return;
          }
        }

        const canScrollX =
          (style.overflowX === 'auto' || style.overflowX === 'scroll') &&
          node.scrollWidth > node.clientWidth + 1;

        if (canScrollX && deltaX !== 0) {
          const atLeft = node.scrollLeft <= 0;
          const atRight = node.scrollLeft + node.clientWidth >= node.scrollWidth - 1;
          if ((deltaX < 0 && !atLeft) || (deltaX > 0 && !atRight)) {
            return;
          }
        }

        node = node.parentElement;
      }

      e.preventDefault();
    };

    root.addEventListener('wheel', handleWheel, { passive: false });
    return () => {
      root.removeEventListener('wheel', handleWheel);
    };
  }, [root]);
}
