import type { KeyboardEvent } from 'react';

/**
 * 日本語入力などの変換中のキー操作かどうかを返します。
 * Safari は変換を確定する Enter の時点で isComposing が false になるため、keyCode 229 も判定に含めます。
 */
export function isImeComposing(e: KeyboardEvent): boolean {
  return e.nativeEvent.isComposing || e.nativeEvent.keyCode === 229;
}
