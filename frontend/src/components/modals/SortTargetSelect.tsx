import { Select } from '@base-ui/react/select';
import { ChevronDownIcon } from '../common/MailIcons';
import { FolderIcon } from '../common/FolderIcon';
import menuStyles from '../common/Menu.module.css';
import { FolderInfo, formatFolderDisplayName } from '../../types/mail';
import styles from './SortTargetSelect.module.css';

interface SortTargetSelectProps {
  ariaLabel: string;
  /** 振り分け先のフォルダー名。未設定なら '' */
  value: string;
  /** 未設定のときに代わりに使われる、上のドメインの設定 */
  inherited?: { domain: string; targetFolder: string };
  targetFolders: FolderInfo[];
  onChange: (value: string) => void;
}

/** 振り分け先の選択欄。標準の <select> にはアイコンを入れられないため、Base UI の Select を使う。 */
export function SortTargetSelect({
  ariaLabel,
  value,
  inherited,
  targetFolders,
  onChange,
}: SortTargetSelectProps) {
  const displayName = (fullName: string) =>
    formatFolderDisplayName(fullName, targetFolders.find((f) => f.fullName === fullName)?.role);
  const options = [
    { value: '', label: inherited ? `（${inherited.domain} と同じ）` : '（未設定）', icon: null },
    ...(value && !targetFolders.some((f) => f.fullName === value)
      ? [{ value, label: `${value}（使えません）`, icon: <FolderIcon folderName={value} /> }]
      : []),
    ...targetFolders.map(({ fullName, role }) => ({
      value: fullName,
      label: formatFolderDisplayName(fullName, role),
      icon: <FolderIcon folderName={fullName} role={role} />,
    })),
  ];
  const selected = options.find((option) => option.value === value);

  return (
    <Select.Root value={value} onValueChange={(next) => onChange(next ?? '')} modal={false}>
      <Select.Trigger
        aria-label={ariaLabel}
        className={value ? `${styles.trigger} ${styles.decided}` : styles.trigger}
      >
        {selected?.icon}
        {/* 閉じているときは、どの設定に従うかより、行き先が分かるようにする */}
        <span className={styles.label}>
          {!value && inherited ? `（${displayName(inherited.targetFolder)}）` : selected?.label}
        </span>
        <ChevronDownIcon />
      </Select.Trigger>
      <Select.Portal>
        <Select.Positioner
          className={menuStyles.positioner}
          align="end"
          sideOffset={4}
          collisionPadding={8}
          alignItemWithTrigger={false}
        >
          <Select.Popup className={`action-menu-dropdown ${styles.popup}`}>
            {options.map((option) => (
              <Select.Item
                key={option.value}
                value={option.value}
                label={option.label}
                className={`action-menu-item ${styles.item}`}
              >
                {option.icon}
                <Select.ItemText className={styles.label}>{option.label}</Select.ItemText>
              </Select.Item>
            ))}
          </Select.Popup>
        </Select.Positioner>
      </Select.Portal>
    </Select.Root>
  );
}
