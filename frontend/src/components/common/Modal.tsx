import React, { useRef, useState } from 'react';
import { Dialog } from '@base-ui/react/dialog';
import { useModalWheelLock } from '../../hooks/useModalWheelLock';

export interface ModalProps {
  isOpen: boolean;
  onClose: () => void;
  /** Escape キー押下時のカスタムハンドラ（未指定時は onClose を呼ぶ） */
  onEscape?: () => void;
  /** Escape キーで閉じる処理を有効にするか（デフォルト: true） */
  closeOnEscape?: boolean;
  ariaLabelledBy?: string;
  ariaLabel?: string;
  zIndex?: number;
  maxWidth?: string;
  backdropClassName?: string;
  dialogClassName?: string;
  children: React.ReactNode;
}

/**
 * 共通モーダルベースコンポーネント。
 * フォーカスの移動・閉じ込め・復帰、Escape、重なったモーダルの制御は Base UI の Dialog に任せる。
 * 背景クリックでは閉じない（入力中の内容を誤って失わないため）。
 */
export function Modal({
  isOpen,
  onClose,
  onEscape,
  closeOnEscape = true,
  ariaLabelledBy,
  ariaLabel,
  zIndex,
  maxWidth,
  backdropClassName,
  dialogClassName,
  children,
}: ModalProps) {
  // 表示されるたびに要素が作り直されるため、ref ではなく state で受け取ってフックへ渡す
  const [backdrop, setBackdrop] = useState<HTMLDivElement | null>(null);
  const popupRef = useRef<HTMLDivElement>(null);
  useModalWheelLock(backdrop);

  const handleOpenChange = (open: boolean, details: Dialog.Root.ChangeEventDetails) => {
    if (open) return;
    if (details.reason === 'escape-key') {
      if (!closeOnEscape) return;
      (onEscape ?? onClose)();
      return;
    }
    onClose();
  };

  // autoFocus などで中の要素が選ばれていればそのまま、なければダイアログ自体にフォーカスを移す
  const getInitialFocus = () =>
    popupRef.current?.contains(document.activeElement) ? false : popupRef.current;

  return (
    <Dialog.Root
      open={isOpen}
      onOpenChange={handleOpenChange}
      modal="trap-focus"
      disablePointerDismissal
    >
      <Dialog.Portal>
        <Dialog.Viewport
          ref={setBackdrop}
          className={backdropClassName ? `modal-backdrop ${backdropClassName}` : 'modal-backdrop'}
          style={{ zIndex }}
        >
          <Dialog.Popup
            ref={popupRef}
            initialFocus={getInitialFocus}
            className={dialogClassName ? `modal-dialog ${dialogClassName}` : 'modal-dialog'}
            style={{ maxWidth }}
            aria-modal="true"
            aria-labelledby={ariaLabelledBy}
            aria-label={ariaLabel}
          >
            {children}
          </Dialog.Popup>
        </Dialog.Viewport>
      </Dialog.Portal>
    </Dialog.Root>
  );
}

export interface ModalCloseButtonProps {
  onClick: () => void;
  title?: string;
  ariaLabel?: string;
  className?: string;
  children?: React.ReactNode;
}

/**
 * モーダルヘッダー用の共通閉じるボタン。
 */
export function ModalCloseButton({
  onClick,
  title,
  ariaLabel = '閉じる',
  className,
  children = '✕',
}: ModalCloseButtonProps) {
  return (
    <button
      type="button"
      onClick={onClick}
      className={className ? `modal-close-button ${className}` : 'modal-close-button'}
      title={title}
      aria-label={ariaLabel}
    >
      {children}
    </button>
  );
}
