import { expect, test, type Page } from '@playwright/test';
import { mockLoggedInApi } from './mockApi';

const bar = (page: Page) => page.getByRole('group', { name: '表示中のメールの処理' });
const barButton = (page: Page, name: string) => bar(page).getByRole('button', { name, exact: true });
const headerButton = (page: Page, name: string) =>
  page.getByRole('banner').getByRole('button', { name, exact: true });
const deleteButton = (page: Page) => barButton(page, 'ごみ箱へ移動');
const title = (page: Page, n: number) => page.getByRole('heading', { name: `件名${n}`, exact: true });

/** 操作の API を記録しながら、メール 1 を開く */
async function openFirstMail(page: Page, path: string) {
  const calls: { api: string; body: Record<string, unknown> }[] = [];
  await mockLoggedInApi(page);
  await page.route(/\/api\/messages\/batch-/, (route) => {
    const api = new URL(route.request().url()).pathname.split('/').pop()!;
    const body = route.request().postDataJSON();
    calls.push({ api, body });
    return route.fulfill({
      json: {
        success: true,
        totalProcessed: 1,
        movedCount: 1,
        skippedCount: 0,
        destinations: { Work: 1 },
        results: [{ uid: body.uids?.[0], targetFolder: 'Work', status: 'MOVED', destUid: null }],
      },
    });
  });
  await page.goto(path);
  await page.getByText('件名1', { exact: true }).first().click();
  await expect(title(page, 1)).toBeVisible();
  return calls;
}

test.describe('スマホ版の処理バー', () => {
  test.use({ viewport: { width: 390, height: 844 } });

  test('確認なしで削除・振り分け・スキップし、次のメールへ進む', async ({ page }) => {
    const calls = await openFirstMail(page, '/mobile/');

    const deleteRes = page.waitForResponse(/\/api\/messages\/batch-delete/);
    await deleteButton(page).click();
    await expect(title(page, 2)).toBeVisible();
    await deleteRes;
    await expect(page.getByRole('status')).toHaveCount(0);

    await barButton(page, 'フラグをつける').click();
    await expect(barButton(page, 'フラグを外す')).toBeVisible();
    const dispatchRes = page.waitForResponse(/\/api\/messages\/batch-dispatch/);
    await barButton(page, '振り分け').click();
    await expect(title(page, 3)).toBeVisible();
    await dispatchRes;
    await expect(page.getByRole('status')).toHaveCount(0);

    await barButton(page, 'スキップ').click();
    await expect(title(page, 4)).toBeVisible();
    // メール 4 は振り分け先が今のフォルダーなので、移動しない知らせは出す
    await barButton(page, '振り分け').click();
    await expect(title(page, 5)).toBeVisible();
    await expect(page.getByText('振り分け先が今のフォルダーのため、移動しませんでした')).toBeVisible();
    await expect(page.getByRole('dialog')).toHaveCount(0);

    const uidsOf = (api: string) => calls.filter((c) => c.api === api).map((c) => c.body.uids);
    expect(uidsOf('batch-delete')).toEqual([[101]]);
    expect(calls.find((c) => c.api === 'batch-dispatch')?.body).toEqual({
      folder: 'INBOX',
      uids: [102],
      includeFlagged: true,
    });
  });

  test('削除に失敗したときは、詳細画面でもエラートーストを出す', async ({ page }) => {
    await openFirstMail(page, '/mobile/');
    await page.route(/\/api\/messages\/batch-delete/, (route) =>
      route.fulfill({ status: 500, json: { error: 'IMAPエラー' } })
    );
    await deleteButton(page).click();
    await expect(title(page, 2)).toBeVisible();
    await expect(page.getByRole('status')).toContainText('IMAPエラー');
  });

  test('処理すると、次のメールへスワイプしたときの動きで切り替わる', async ({ page }) => {
    await openFirstMail(page, '/mobile/');
    await page.evaluate(() => {
      document.addEventListener('animationstart', (e) => {
        const log = document.documentElement.dataset;
        if (e.animationName.startsWith('mobileSlideIn')) log.slides = `${log.slides ?? ''}${e.animationName} `;
      });
    });
    const buttons = [deleteButton(page), barButton(page, 'スキップ'), barButton(page, '振り分け')];
    for (const [n, button] of buttons.entries()) {
      await button.click();
      await expect(title(page, n + 2)).toBeVisible();
      await expect(page.locator('html')).toHaveAttribute('data-slides', 'mobileSlideInNext '.repeat(n + 1));
    }
  });

  test('移動・削除・フラグ・3点メニューは処理バーの振り分けの右側に文字なしで並び、移動すると移動先の通知が出る', async ({ page }) => {
    await openFirstMail(page, '/mobile/');
    await expect(bar(page).getByRole('button')).toHaveText(['スキップ', '振り分け', '', '', '', '']);
    const moveButton = barButton(page, 'フォルダーへ移動');
    const moreButton = barButton(page, 'その他の操作');
    const xs = await Promise.all(
      [
        barButton(page, 'スキップ'),
        barButton(page, '振り分け'),
        moveButton,
        deleteButton(page),
        barButton(page, 'フラグをつける'),
        moreButton,
      ].map(async (button) => (await button.boundingBox())!.x)
    );
    expect(xs).toEqual([...xs].sort((a, b) => a - b));
    for (const label of ['フォルダーへ移動', 'ごみ箱へ移動', 'フラグをつける', '振り分け', 'その他の操作']) {
      await expect(headerButton(page, label)).toHaveCount(0);
    }

    await moreButton.click();
    const menu = page.getByRole('menu');
    await expect(menu).toBeVisible();
    const menuBox = (await menu.boundingBox())!;
    const barBox = (await bar(page).boundingBox())!;
    expect(menuBox.y).toBeGreaterThanOrEqual(0);
    expect(menuBox.y + menuBox.height).toBeLessThanOrEqual(barBox.y + 1);
    expect(menuBox.x + menuBox.width).toBeLessThanOrEqual(page.viewportSize()!.width);
    await page.keyboard.press('Escape');
    await expect(menu).toHaveCount(0);

    await moveButton.click();
    const dialog = page.getByRole('dialog');
    await expect(dialog).toBeVisible();
    await dialog.getByRole('button', { name: '移動する' }).click();
    await expect(page.getByRole('status')).toContainText('1通のメールを「');
    await expect(page.getByRole('status')).toContainText('へ移動しました');
  });

  test('詳細画面から「保存後に全件振り分け」を実行すると、移動済みのメールを閉じて一覧へ戻る', async ({ page }) => {
    await openFirstMail(page, '/mobile/');
    await page.route('**/api/sort-rules', (route) =>
      route.request().method() === 'PUT'
        ? route.fulfill({ json: { ...route.request().postDataJSON(), maxRules: 300 } })
        : route.fallback()
    );
    await page.getByRole('button', { name: 'アカウント・メニューを開閉' }).click();
    await page.getByRole('menuitem', { name: '振り分け設定' }).click();
    const settings = page.getByRole('dialog', { name: '振り分け設定' });
    await settings.getByLabel('保存後に全件振り分け').check();
    await settings.getByRole('button', { name: '保存' }).click();

    const confirm = page.getByRole('dialog', { name: 'フォルダー全件の振り分け' });
    await expect(confirm).toBeVisible();
    // 振り分け後の再読み込みでは、開いていたメール 1 が一覧からなくなっている
    await page.route('**/api/messages/stream*', (route) =>
      route.fulfill({
        contentType: 'text/event-stream',
        body:
          'event: meta\ndata: {"page":1,"size":10,"totalMessages":0,"totalPages":1,"folderTotalMessages":0,"hasNext":false,"hasPrevious":false,"sortSupported":true}\n\n' +
          'event: chunk\ndata: {"chunkIndex":0,"emails":[]}\n\n' +
          'event: done\ndata: {}\n\n',
      })
    );
    await confirm.getByRole('button', { name: '振り分ける' }).click();
    await page.getByRole('dialog').getByRole('button', { name: '閉じる' }).click();
    await expect(bar(page)).toHaveCount(0);
    await expect(page.getByText('メールはありません')).toBeVisible();
  });

  test('文字サイズ「大」と狭い幅でも、処理バーのラベルと上部のボタンが収まる', async ({ page }) => {
    await page.setViewportSize({ width: 320, height: 640 });
    await openFirstMail(page, '/mobile/');
    await page.evaluate(() => document.documentElement.setAttribute('data-font-size', 'large'));
    const barButtons = await bar(page).getByRole('button').all();
    expect(barButtons).toHaveLength(6);
    for (const button of barButtons) {
      expect(await button.evaluate((el) => el.scrollWidth <= el.clientWidth)).toBe(true);
      const box = (await button.boundingBox())!;
      expect(box.x).toBeGreaterThanOrEqual(0);
      expect(box.x + box.width).toBeLessThanOrEqual(320);
    }
    const header = page.getByRole('banner');
    expect(await header.evaluate((el) => el.scrollWidth <= el.clientWidth)).toBe(true);
    for (const button of await header.getByRole('button').all()) {
      const box = (await button.boundingBox())!;
      expect(box.x).toBeGreaterThanOrEqual(0);
      expect(box.x + box.width).toBeLessThanOrEqual(320);
    }
  });

  test('最後の 1 件まで処理すると、結果と終わりを知らせて一覧へ戻る', async ({ page }) => {
    await openFirstMail(page, '/mobile/');
    for (let n = 1; n < 10; n++) {
      await expect(title(page, n)).toBeVisible();
      await deleteButton(page).click();
    }
    await expect(title(page, 10)).toBeVisible();
    await barButton(page, '振り分け').click();
    await expect(page.getByText('「Work」へ振り分けました。最後のメールまで確認しました')).toBeVisible();
    await expect(bar(page)).toHaveCount(0);
  });
});

test('PC版では処理バーを出さない', async ({ page }) => {
  await openFirstMail(page, '/');
  await expect(bar(page)).toHaveCount(0);
});
