'use client';

import { useEffect, useRef, useCallback } from 'react';

export interface MobileFontScaleConfig {
  targetScale: number;
  maxFactor: number;
}

export function useMailIframe(
  scrollContainerRef: React.RefObject<HTMLElement | null>,
  onOpenExternalLink?: (url: string) => void,
  onHorizontalSwipe?: (direction: 'prev' | 'next') => void,
  renderKey?: string,
  onContentReady?: () => void,
  onHorizontalSwipeDrag?: (dx: number | null) => void,
  mobileFontScaleConfig?: MobileFontScaleConfig
) {
  const iframeRef = useRef<HTMLIFrameElement>(null);
  const onOpenExternalLinkRef = useRef(onOpenExternalLink);
  onOpenExternalLinkRef.current = onOpenExternalLink;
  const onHorizontalSwipeRef = useRef(onHorizontalSwipe);
  onHorizontalSwipeRef.current = onHorizontalSwipe;
  const onHorizontalSwipeDragRef = useRef(onHorizontalSwipeDrag);
  onHorizontalSwipeDragRef.current = onHorizontalSwipeDrag;
  const onContentReadyRef = useRef(onContentReady);
  onContentReadyRef.current = onContentReady;
  const mobileFontScaleConfigRef = useRef(mobileFontScaleConfig);
  mobileFontScaleConfigRef.current = mobileFontScaleConfig;
  const initializedDocsRef = useRef<WeakSet<Document>>(new WeakSet());
  const observedImagesRef = useRef<WeakSet<HTMLImageElement>>(new WeakSet());
  const origFontSizesRef = useRef<WeakMap<Element, number>>(new WeakMap());
  const origLineHeightsRef = useRef<WeakMap<Element, number | null>>(new WeakMap());
  const scaleTimerRef = useRef<number | null>(null);

  // iframe内でのスクロールイベント（ホイール・タッチ）転送および外部リンククリック捕捉
  const setupIframeInteractions = useCallback(
    (iframe: HTMLIFrameElement, doc: Document) => {
      if (initializedDocsRef.current.has(doc)) return;
      initializedDocsRef.current.add(doc);

      try {
        const iwin = iframe.contentWindow;
        if (!iwin) return;

        // 1. リンククリック（左クリック・中クリック）を Capture フェーズで捕捉し、確認モーダルを開く
        const handleLinkClick = (e: MouseEvent) => {
          const target = e.target as Element | null;
          if (!target || typeof target.closest !== 'function') return;
          const anchor = target.closest('a[href]') as HTMLAnchorElement | null;
          if (!anchor) return;

          const rawHref = (anchor.getAttribute('href') || '').trim();
          if (!rawHref) return;

          const lower = rawHref.toLowerCase();
          if (
            lower.startsWith('http://') ||
            lower.startsWith('https://') ||
            lower.startsWith('mailto:') ||
            lower.startsWith('tel:')
          ) {
            e.preventDefault();
            e.stopPropagation();
            if (e.type === 'click' || (e.type === 'auxclick' && e.button === 1)) {
              onOpenExternalLinkRef.current?.(rawHref);
            }
          } else if (!lower.startsWith('#')) {
            // その他の未知のスキーム等による遷移も防止
            e.preventDefault();
          }
        };

        doc.addEventListener('click', handleLinkClick, { capture: true });
        doc.addEventListener('auxclick', handleLinkClick, { capture: true });

        // 2. スマホ向けタッチスクロール（rAFバッチ＋絶対オフセット＋慣性スクロール）および左右スワイプによる前後メール切替
        let touchStartX = 0;
        let touchStartY = 0;
        let startScrollTop = 0;
        let pendingScrollTop: number | null = null;
        let scrollRafId: number | null = null;
        let isValidSingleTouch = false;
        let isHorizontalDragging = false;
        let isVerticalScrolling = false;
        let wasMultiTouch = false;
        let momentumRafId: number | null = null;
        let velocitySamples: Array<{ y: number; t: number }> = [];

        const isViewportZoomed = () => (window.visualViewport?.scale ?? 1) > 1.02;

        const stopMomentum = () => {
          if (momentumRafId !== null) {
            cancelAnimationFrame(momentumRafId);
            momentumRafId = null;
          }
        };

        const flushScrollRaf = () => {
          scrollRafId = null;
          if (pendingScrollTop !== null && scrollContainerRef.current) {
            scrollContainerRef.current.scrollTop = pendingScrollTop;
            pendingScrollTop = null;
          }
        };

        const scheduleScrollTop = (nextTop: number) => {
          pendingScrollTop = nextTop;
          if (scrollRafId === null) {
            scrollRafId = requestAnimationFrame(flushScrollRaf);
          }
        };

        const startMomentum = (initialVelocityPxPerMs: number) => {
          stopMomentum();
          let velocity = initialVelocityPxPerMs;
          let lastTime = performance.now();

          const step = (now: number) => {
            const container = scrollContainerRef.current;
            if (!container) {
              momentumRafId = null;
              return;
            }
            const dt = Math.min(32, Math.max(1, now - lastTime));
            lastTime = now;

            const prevTop = container.scrollTop;
            container.scrollTop += velocity * dt;
            const moved = Math.abs(container.scrollTop - prevTop);

            // 60fps基準で指数減衰（摩擦係数 0.94）
            velocity *= Math.pow(0.94, dt / 16.67);

            if (Math.abs(velocity) < 0.03 || (moved === 0 && Math.abs(velocity * dt) >= 1)) {
              momentumRafId = null;
              return;
            }
            momentumRafId = requestAnimationFrame(step);
          };

          momentumRafId = requestAnimationFrame(step);
        };

        const handleTouchStart = (e: TouchEvent) => {
          stopMomentum();
          if (scrollRafId !== null) {
            cancelAnimationFrame(scrollRafId);
            scrollRafId = null;
          }
          pendingScrollTop = null;
          isHorizontalDragging = false;
          isVerticalScrolling = false;
          velocitySamples = [];
          if (e.touches && e.touches.length >= 2) {
            wasMultiTouch = true;
            isValidSingleTouch = false;
            return;
          }
          if (e.touches && e.touches.length === 1 && !wasMultiTouch && !isViewportZoomed()) {
            touchStartX = e.touches[0].screenX;
            touchStartY = e.touches[0].screenY;
            startScrollTop = scrollContainerRef.current ? scrollContainerRef.current.scrollTop : 0;
            isValidSingleTouch = true;
            velocitySamples.push({ y: touchStartY, t: performance.now() });
          } else {
            isValidSingleTouch = false;
          }
        };
        const handleTouchMove = (e: TouchEvent) => {
          if (!e.touches || e.touches.length !== 1 || wasMultiTouch || isViewportZoomed()) {
            if (e.touches && e.touches.length >= 2) {
              wasMultiTouch = true;
            }
            isValidSingleTouch = false;
            if (isHorizontalDragging) {
              isHorizontalDragging = false;
              onHorizontalSwipeDragRef.current?.(null);
            }
            return;
          }
          const currentX = e.touches[0].screenX;
          const currentY = e.touches[0].screenY;
          const dx = currentX - touchStartX;
          const dy = currentY - touchStartY;
          if (!isHorizontalDragging && Math.abs(dy) > 25 && Math.abs(dy) > Math.abs(dx)) {
            // 縦スクロールと判定し、このタッチでの横スワイプを無効化
            isValidSingleTouch = false;
          }
          if (isValidSingleTouch && !isVerticalScrolling && (isHorizontalDragging || (Math.abs(dx) > 12 && Math.abs(dx) > Math.abs(dy) * 1.3))) {
            isHorizontalDragging = true;
            onHorizontalSwipeDragRef.current?.(dx);
          } else if (!isHorizontalDragging && scrollContainerRef.current) {
            if (Math.abs(dy) > 12 && Math.abs(dy) >= Math.abs(dx)) {
              isVerticalScrolling = true;
            }
            if (Math.abs(dy) > 3 && Math.abs(dy) >= Math.abs(dx) && e.cancelable) {
              // ブラウザの二重スクロール（scroll chaining）を防ぎ、JS側で1フレーム1回滑らかに追従
              e.preventDefault();
            }
            scheduleScrollTop(startScrollTop + (touchStartY - currentY));
            const now = performance.now();
            velocitySamples.push({ y: currentY, t: now });
            while (velocitySamples.length > 2 && now - velocitySamples[0].t > 100) {
              velocitySamples.shift();
            }
          }
        };
        const handleTouchEnd = (e: TouchEvent) => {
          const wasHorizontalDragging = isHorizontalDragging;
          isHorizontalDragging = false;
          isVerticalScrolling = false;
          if (scrollRafId !== null) {
            cancelAnimationFrame(scrollRafId);
            flushScrollRaf();
          }
          const remainingTouches = e.touches ? e.touches.length : 0;
          if (wasMultiTouch || isViewportZoomed()) {
            isValidSingleTouch = false;
            if (remainingTouches === 0) {
              wasMultiTouch = false;
            }
            if (wasHorizontalDragging) {
              onHorizontalSwipeDragRef.current?.(null);
            }
            return;
          }
          if (!e.changedTouches || e.changedTouches.length !== 1) {
            isValidSingleTouch = false;
            if (wasHorizontalDragging) {
              onHorizontalSwipeDragRef.current?.(null);
            }
            return;
          }
          const dx = e.changedTouches[0].screenX - touchStartX;
          const dy = e.changedTouches[0].screenY - touchStartY;
          const canSwipe = isValidSingleTouch;
          isValidSingleTouch = false;

          const minRatio = wasHorizontalDragging ? 1.2 : 1.5;
          if (canSwipe && Math.abs(dx) >= 60 && Math.abs(dx) >= Math.abs(dy) * minRatio) {
            onHorizontalSwipeRef.current?.(dx > 0 ? 'prev' : 'next');
            return;
          }
          if (wasHorizontalDragging) {
            onHorizontalSwipeDragRef.current?.(null);
            return;
          }

          // 縦スクロールのフリック時に慣性スクロールを開始
          const now = performance.now();
          if (velocitySamples.length >= 2) {
            const last = velocitySamples[velocitySamples.length - 1];
            const first = velocitySamples[0];
            const dt = last.t - first.t;
            if (now - last.t < 80 && dt > 5) {
              // scrollTop は下スワイプ(指上移動)で増えるため符号反転
              const velocity = (first.y - last.y) / dt;
              if (Math.abs(velocity) > 0.15) {
                startMomentum(Math.max(-4.5, Math.min(4.5, velocity)));
              }
            }
          }
        };
        const handleTouchCancel = () => {
          isValidSingleTouch = false;
          isVerticalScrolling = false;
          wasMultiTouch = false;
          stopMomentum();
          if (scrollRafId !== null) {
            cancelAnimationFrame(scrollRafId);
            scrollRafId = null;
          }
          pendingScrollTop = null;
          if (isHorizontalDragging) {
            isHorizontalDragging = false;
            onHorizontalSwipeDragRef.current?.(null);
          }
        };
        iwin.addEventListener('touchstart', handleTouchStart, { passive: true });
        iwin.addEventListener('touchmove', handleTouchMove, { passive: false });
        iwin.addEventListener('touchend', handleTouchEnd, { passive: true });
        iwin.addEventListener('touchcancel', handleTouchCancel, { passive: true });
      } catch (e) {
        console.warn('setupIframeInteractions failed:', e);
      }
    },
    [scrollContainerRef]
  );

  // 固定幅メールの画面幅自動縮小（オートスケール）および高さ最適化処理
  const applyAutoScale = useCallback((iframe: HTMLIFrameElement, doc: Document) => {
    try {
      if (!doc.body || !doc.documentElement) return;

      doc.body.style.transform = 'none';
      doc.body.style.removeProperty('width');
      doc.documentElement.style.overflowX = 'visible';
      doc.body.style.overflowX = 'visible';

      // spacer.gif（1x1 等）が CSS の `img { max-width: 100%; height: auto; }` により
      // 正方形へ引き伸ばされるのを防ぐため、極小画像では HTML の height 属性を優先する
      const bodyImages = doc.body.querySelectorAll('img');
      for (let i = 0; i < bodyImages.length; i++) {
        const img = bodyImages[i];
        if (!img.complete || img.naturalWidth <= 0 || img.naturalHeight <= 0) continue;
        if (img.naturalWidth <= 4 && img.naturalHeight <= 4) {
          const rawHeight = img.getAttribute('height')?.trim();
          if (rawHeight && /^\d+(?:\.\d+)?$/.test(rawHeight)) {
            img.style.setProperty('height', `${rawHeight}px`, 'important');
          }
        }
      }

      const iframeWidth = iframe.clientWidth;
      if (iframeWidth <= 0) return;

      const bodyPaddingRight = doc.defaultView
        ? parseFloat(doc.defaultView.getComputedStyle(doc.body).paddingRight) || 0
        : 0;
      const measureLayout = () => {
        const rawWidth = Math.max(doc.body.scrollWidth, doc.documentElement.scrollWidth);
        const overflows = rawWidth > iframeWidth + 5;
        const targetWidth = overflows ? rawWidth + bodyPaddingRight : rawWidth;
        const nextScale = overflows ? iframeWidth / targetWidth : 1;
        return { overflows, targetWidth, scale: nextScale };
      };

      let { overflows, targetWidth, scale } = measureLayout();

      const fontConfig = mobileFontScaleConfigRef.current;
      if (fontConfig && fontConfig.targetScale > 0 && doc.defaultView) {
        const baseFactor = Math.min(fontConfig.maxFactor, fontConfig.targetScale / scale);
        const allElements = doc.body.querySelectorAll('*');
        const fontUpdates: Array<[HTMLElement, number, number | null]> = [];
        for (let i = 0; i < allElements.length; i++) {
          const el = allElements[i] as HTMLElement;
          const tag = el.tagName;
          if (tag === 'STYLE' || tag === 'SCRIPT' || tag === 'SVG') continue;

          let hasDirectText = false;
          for (let c = 0; c < el.childNodes.length; c++) {
            const node = el.childNodes[c];
            if (node.nodeType === 3 && node.nodeValue && node.nodeValue.trim().length > 0) {
              hasDirectText = true;
              break;
            }
          }
          if (!hasDirectText) continue;

          let origFs = origFontSizesRef.current.get(el);
          let origLh = origLineHeightsRef.current.get(el);
          if (origFs === undefined) {
            const cs = doc.defaultView.getComputedStyle(el);
            if (cs.whiteSpace === 'nowrap') continue;
            if (cs.position === 'absolute' || cs.position === 'fixed') continue;
            const parsed = parseFloat(cs.fontSize);
            if (!Number.isFinite(parsed) || parsed <= 0) continue;
            origFs = parsed;
            origFontSizesRef.current.set(el, origFs);

            const parsedLh = cs.lineHeight !== 'normal' ? parseFloat(cs.lineHeight) : NaN;
            origLh = Number.isFinite(parsedLh) && parsedLh > 0 ? parsedLh : null;
            origLineHeightsRef.current.set(el, origLh);
          }
          const factor = origFs >= 24 ? Math.min(baseFactor, 1.25 / scale, fontConfig.maxFactor) : baseFactor;
          if (factor > 1.01) {
            const nextFs = origFs * factor;
            const nextLh =
              origLh !== undefined && origLh !== null
                ? Math.max(origLh * factor, nextFs * 1.25)
                : null;
            fontUpdates.push([el, nextFs, nextLh]);
          }
        }
        for (let i = 0; i < fontUpdates.length; i++) {
          const [el, nextFs, nextLh] = fontUpdates[i];
          el.style.setProperty('font-size', `${nextFs.toFixed(2)}px`, 'important');
          if (nextLh !== null) {
            el.style.setProperty('line-height', `${nextLh.toFixed(2)}px`, 'important');
          }
          const inlineHeight = el.style.height;
          if (inlineHeight && inlineHeight.endsWith('px') && el.style.overflow !== 'hidden') {
            el.style.setProperty('min-height', inlineHeight, 'important');
            el.style.setProperty('height', 'auto', 'important');
          }
        }
        ({ overflows, targetWidth, scale } = measureLayout());
      }

      if (overflows) {
        doc.body.style.setProperty('width', `${targetWidth}px`, 'important');
        doc.body.style.transformOrigin = '0 0';
        doc.body.style.transform = `scale(${scale})`;
        doc.documentElement.style.overflowX = 'hidden';
      } else {
        doc.documentElement.style.overflowX = 'hidden';
        doc.body.style.overflowX = 'hidden';
      }

      // コンテンツ実高さを取得（ビューポート高さを拾う documentElement.offsetHeight は使わず body の実高さを参照）
      const contentHeight = Math.max(
        doc.body.scrollHeight,
        doc.body.offsetHeight
      );

      const targetHeight = Math.max(300, Math.ceil(contentHeight * scale) + 16);
      const currentHeight = parseFloat(iframe.style.height) || 0;

      // 差分が有意な場合のみ高さを更新（微小な振動・再計算ループを防止）
      if (Math.abs(currentHeight - targetHeight) > 8) {
        iframe.style.height = `${targetHeight}px`;
      }

      // 初回表示時のデフォルト150pxガタつき防止: 正しい高さをセットした後に可視化
      if (iframe.style.opacity !== '1') {
        iframe.style.opacity = '1';
      }
    } catch (e) {
      console.warn('applyAutoScale error:', e);
      if (iframe) iframe.style.opacity = '1';
    }
  }, []);

  const scheduleAutoScale = useCallback(
    (iframe: HTMLIFrameElement, doc: Document) => {
      if (scaleTimerRef.current !== null) {
        window.clearTimeout(scaleTimerRef.current);
      }
      scaleTimerRef.current = window.setTimeout(() => {
        scaleTimerRef.current = null;
        window.requestAnimationFrame(() => {
          applyAutoScale(iframe, doc);
        });
      }, 60);
    },
    [applyAutoScale]
  );

  const activateIframeDocument = useCallback(
    (iframe: HTMLIFrameElement, doc: Document) => {
      setupIframeInteractions(iframe, doc);

      const images = doc.querySelectorAll('img');
      images.forEach((img) => {
        if (!img.complete && !observedImagesRef.current.has(img)) {
          observedImagesRef.current.add(img);
          const onImgSettled = () => scheduleAutoScale(iframe, doc);
          img.addEventListener('load', onImgSettled, { once: true });
          img.addEventListener('error', onImgSettled, { once: true });
        }
      });

      applyAutoScale(iframe, doc);
      onContentReadyRef.current?.();
    },
    [applyAutoScale, scheduleAutoScale, setupIframeInteractions]
  );

  // 外部画像の読み込み完了（onLoad）を待たず、HTMLのDOM構築完了時点で即座に段階的表示を開始する
  useEffect(() => {
    if (!renderKey) return;
    let cancelled = false;
    let readyNotified = false;
    const startedAt = Date.now();

    const tryActivateEarly = () => {
      if (cancelled || readyNotified) return true;
      const iframe = iframeRef.current;
      if (!iframe) return false;
      try {
        const doc = iframe.contentDocument;
        if (!doc || !doc.body) return false;

        const isSrcDoc = doc.location?.href === 'about:srcdoc';
        const isInteractiveOrComplete =
          doc.readyState === 'interactive' || doc.readyState === 'complete';
        const hasRenderedContent =
          doc.body.childNodes.length > 0 && Date.now() - startedAt >= 150;

        if (isSrcDoc && (isInteractiveOrComplete || hasRenderedContent)) {
          readyNotified = true;
          activateIframeDocument(iframe, doc);
          return true;
        }
      } catch {
        // ignore transient access errors while srcdoc is initializing
      }
      return false;
    };

    const intervalId = setInterval(() => {
      if (tryActivateEarly() || Date.now() - startedAt > 10000) {
        clearInterval(intervalId);
      }
    }, 40);

    return () => {
      cancelled = true;
      clearInterval(intervalId);
    };
  }, [renderKey, activateIframeDocument]);

  const handleIframeLoad = useCallback(() => {
    const iframe = iframeRef.current;
    if (!iframe) return;

    try {
      const doc = iframe.contentDocument;
      if (!doc || !doc.body) return;

      activateIframeDocument(iframe, doc);
    } catch (e) {
      console.warn('handleIframeLoad error:', e);
    }
  }, [activateIframeDocument]);

  useEffect(() => {
    const handleResize = () => {
      const iframe = iframeRef.current;
      if (iframe?.contentDocument) {
        scheduleAutoScale(iframe, iframe.contentDocument);
      }
    };
    window.addEventListener('resize', handleResize);

    let observer: ResizeObserver | null = null;
    if (typeof ResizeObserver !== 'undefined' && iframeRef.current) {
      let lastWidth = iframeRef.current.clientWidth;
      observer = new ResizeObserver(() => {
        const iframe = iframeRef.current;
        if (iframe && iframe.contentDocument && Math.abs(iframe.clientWidth - lastWidth) > 4) {
          lastWidth = iframe.clientWidth;
          scheduleAutoScale(iframe, iframe.contentDocument);
        }
      });
      observer.observe(iframeRef.current);
    }

    return () => {
      window.removeEventListener('resize', handleResize);
      observer?.disconnect();
      if (scaleTimerRef.current !== null) {
        window.clearTimeout(scaleTimerRef.current);
        scaleTimerRef.current = null;
      }
    };
  }, [scheduleAutoScale]);

  return {
    iframeRef,
    handleIframeLoad,
  };
}
