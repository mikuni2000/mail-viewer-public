import React from 'react';
import { Tabs as BaseTabs } from '@base-ui/react/tabs';
import styles from './Tabs.module.css';

export interface TabsProps<T extends string> {
  value: T;
  onChange: (value: T) => void;
  items: ReadonlyArray<{ value: T; label: string }>;
  ariaLabel: string;
  panelRef?: React.Ref<HTMLDivElement>;
  panelClassName?: string;
  /** 選択中のタブの内容 */
  children: React.ReactNode;
}

/**
 * 画面の内容を切り替える共通タブ。縦に並ぶ flex の中に置くと、内容の欄が残りの高さを使う。
 */
export function Tabs<T extends string>({
  value,
  onChange,
  items,
  ariaLabel,
  panelRef,
  panelClassName,
  children,
}: TabsProps<T>) {
  return (
    <BaseTabs.Root value={value} onValueChange={onChange} className={styles.root}>
      <BaseTabs.List activateOnFocus aria-label={ariaLabel} className={styles.list}>
        {items.map((item) => (
          <BaseTabs.Tab key={item.value} value={item.value} className={styles.tab}>
            {item.label}
          </BaseTabs.Tab>
        ))}
      </BaseTabs.List>
      <BaseTabs.Panel ref={panelRef} value={value} className={panelClassName}>
        {children}
      </BaseTabs.Panel>
    </BaseTabs.Root>
  );
}
