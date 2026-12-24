import React, { useCallback, useRef, useState } from 'react';
import { useQuery, useQueryClient } from '@tanstack/react-query';
import type { FolderInfo } from '../types/mail';
import { queryKeys } from '../api/queries';

/**
 * フォルダー一覧を TanStack Query キャッシュ (`queryKeys.folderCounts`) 上に保持し、
 * 従来の `setFolders` インターフェース互換で楽観更新・リセットを行えるフック。
 */
export function useFolderState() {
  const queryClient = useQueryClient();
  const { data: folders = [] } = useQuery<FolderInfo[]>({
    queryKey: queryKeys.folderCounts,
    queryFn: async () => [],
    enabled: false,
  });

  const [foldersLoading, setFoldersLoading] = useState<boolean>(false);
  const foldersLoadingRef = useRef<boolean>(false);

  const setFolders: React.Dispatch<React.SetStateAction<FolderInfo[]>> = useCallback(
    (updater) => {
      queryClient.setQueryData<FolderInfo[]>(queryKeys.folderCounts, (prev = []) =>
        typeof updater === 'function' ? updater(prev) : updater
      );
    },
    [queryClient]
  );

  return {
    folders,
    setFolders,
    foldersLoading,
    setFoldersLoading,
    foldersLoadingRef,
  };
}
