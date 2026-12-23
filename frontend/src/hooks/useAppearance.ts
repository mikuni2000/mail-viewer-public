'use client';

import { useState, useEffect, useCallback } from 'react';

export type ThemeMode = 'light-blue' | 'light-orange' | 'light-gray' | 'dark';
export type FontSize = 'small' | 'medium' | 'large';
export type LayoutMode = 'horizontal' | 'vertical' | 'single';

const THEME_STORAGE_KEY = 'mail_viewer_theme';
const FONT_SIZE_STORAGE_KEY = 'mail_viewer_font_size';
const LAYOUT_MODE_STORAGE_KEY = 'mail_viewer_layout_mode';

function normalizeTheme(raw: string | null): ThemeMode | null {
  if (raw === 'light' || raw === 'light-blue') return 'light-blue';
  if (raw === 'light-orange') return 'light-orange';
  if (raw === 'light-gray') return 'light-gray';
  if (raw === 'dark') return 'dark';
  return null;
}

function applyThemeToDom(theme: ThemeMode) {
  if (theme === 'dark') {
    document.documentElement.setAttribute('data-theme', 'dark');
    document.documentElement.removeAttribute('data-light-theme');
  } else {
    document.documentElement.setAttribute('data-theme', 'light');
    document.documentElement.setAttribute('data-light-theme', theme.replace('light-', ''));
  }
}

export function useAppearance() {
  const [theme, setThemeState] = useState<ThemeMode>('light-blue');
  const [fontSize, setFontSizeState] = useState<FontSize>('medium');
  const [layoutMode, setLayoutModeState] = useState<LayoutMode>('horizontal');
  const [mounted, setMounted] = useState<boolean>(false);

  // 初回マウント時にlocalStorageまたはシステム設定から復元
  useEffect(() => {
    try {
      const savedTheme = normalizeTheme(localStorage.getItem(THEME_STORAGE_KEY));
      const initialTheme: ThemeMode =
        savedTheme ??
        (window.matchMedia?.('(prefers-color-scheme: dark)').matches ? 'dark' : 'light-blue');

      const savedFontSize = localStorage.getItem(FONT_SIZE_STORAGE_KEY) as FontSize | null;
      let initialFontSize: FontSize = 'medium';
      if (savedFontSize === 'small' || savedFontSize === 'medium' || savedFontSize === 'large') {
        initialFontSize = savedFontSize;
      }

      const savedLayoutMode = localStorage.getItem(LAYOUT_MODE_STORAGE_KEY) as LayoutMode | null;
      let initialLayoutMode: LayoutMode = 'horizontal';
      if (
        savedLayoutMode === 'horizontal' ||
        savedLayoutMode === 'vertical' ||
        savedLayoutMode === 'single'
      ) {
        initialLayoutMode = savedLayoutMode;
      }

      setThemeState(initialTheme);
      setFontSizeState(initialFontSize);
      setLayoutModeState(initialLayoutMode);
      applyThemeToDom(initialTheme);
      document.documentElement.setAttribute('data-font-size', initialFontSize);
    } catch (e) {
      console.warn('useAppearance init error:', e);
    }
    setMounted(true);
  }, []);

  const setTheme = useCallback((newTheme: ThemeMode) => {
    setThemeState(newTheme);
    try {
      localStorage.setItem(THEME_STORAGE_KEY, newTheme);
      applyThemeToDom(newTheme);
    } catch (e) {
      console.warn('setTheme error:', e);
    }
  }, []);

  const setFontSize = useCallback((newSize: FontSize) => {
    setFontSizeState(newSize);
    try {
      localStorage.setItem(FONT_SIZE_STORAGE_KEY, newSize);
      document.documentElement.setAttribute('data-font-size', newSize);
    } catch (e) {
      console.warn('setFontSize error:', e);
    }
  }, []);

  const setLayoutMode = useCallback((newMode: LayoutMode) => {
    setLayoutModeState(newMode);
    try {
      localStorage.setItem(LAYOUT_MODE_STORAGE_KEY, newMode);
    } catch (e) {
      console.warn('setLayoutMode error:', e);
    }
  }, []);

  return {
    theme,
    fontSize,
    layoutMode,
    setTheme,
    setFontSize,
    setLayoutMode,
    mounted,
  };
}
