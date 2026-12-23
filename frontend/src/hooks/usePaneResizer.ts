'use client';

import React, { useState, useEffect, useRef } from 'react';

/**
 * PC 版一覧ペインと詳細ペインの境界リサイズ（横幅・高さ）および localStorage 永続化を管理するフック。
 */
export function usePaneResizer(layoutMode: 'horizontal' | 'vertical' | 'single') {
  const [listPanelWidth, setListPanelWidth] = useState<number>(420);
  const [listPanelHeight, setListPanelHeight] = useState<number>(320);
  const [isResizing, setIsResizing] = useState<boolean>(false);
  const containerRef = useRef<HTMLElement | null>(null);

  useEffect(() => {
    try {
      const savedW = localStorage.getItem('mailListPanelWidth');
      if (savedW) {
        const parsedW = parseInt(savedW, 10);
        if (!isNaN(parsedW) && parsedW >= 280 && parsedW <= 900) {
          setListPanelWidth(parsedW);
        }
      }
      const savedH = localStorage.getItem('mailListPanelHeight');
      if (savedH) {
        const parsedH = parseInt(savedH, 10);
        if (!isNaN(parsedH) && parsedH >= 160 && parsedH <= 750) {
          setListPanelHeight(parsedH);
        }
      }
    } catch (_) {}
  }, []);

  const handleResizeStart = (e: React.MouseEvent) => {
    e.preventDefault();
    setIsResizing(true);
  };

  const resetPaneSize = () => {
    if (layoutMode === 'vertical') {
      setListPanelHeight(320);
      try {
        localStorage.setItem('mailListPanelHeight', '320');
      } catch (_) {}
    } else {
      setListPanelWidth(420);
      try {
        localStorage.setItem('mailListPanelWidth', '420');
      } catch (_) {}
    }
  };

  useEffect(() => {
    if (!isResizing) return;

    const handleMouseMove = (e: MouseEvent) => {
      if (layoutMode === 'vertical') {
        let offsetTop = 56;
        let containerHeight = window.innerHeight - 56;
        if (containerRef.current) {
          const rect = containerRef.current.getBoundingClientRect();
          offsetTop = rect.top;
          containerHeight = rect.height;
        }
        const newHeight = Math.max(
          160,
          Math.min(containerHeight - 200, e.clientY - offsetTop)
        );
        setListPanelHeight(newHeight);
      } else {
        let offsetLeft = 0;
        let containerWidth = window.innerWidth;
        if (containerRef.current) {
          const rect = containerRef.current.getBoundingClientRect();
          offsetLeft = rect.left;
          containerWidth = rect.width;
        }
        const newWidth = Math.max(
          280,
          Math.min(containerWidth - 320, e.clientX - offsetLeft)
        );
        setListPanelWidth(newWidth);
      }
    };

    const handleMouseUp = () => {
      setIsResizing(false);
      if (layoutMode === 'vertical') {
        setListPanelHeight((curr) => {
          try {
            localStorage.setItem('mailListPanelHeight', String(curr));
          } catch (_) {}
          return curr;
        });
      } else {
        setListPanelWidth((curr) => {
          try {
            localStorage.setItem('mailListPanelWidth', String(curr));
          } catch (_) {}
          return curr;
        });
      }
    };

    window.addEventListener('mousemove', handleMouseMove);
    window.addEventListener('mouseup', handleMouseUp);
    return () => {
      window.removeEventListener('mousemove', handleMouseMove);
      window.removeEventListener('mouseup', handleMouseUp);
    };
  }, [isResizing, layoutMode]);

  return {
    listPanelWidth,
    listPanelHeight,
    isResizing,
    containerRef,
    handleResizeStart,
    resetPaneSize,
  };
}
