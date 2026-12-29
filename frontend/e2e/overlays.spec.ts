import { expect, test, type Locator, type Page } from '@playwright/test';
import { mockLoggedInApi } from './mockApi';

const mailRow = (page: Page, n: number) => page.getByText(`件名${n}`, { exact: true }).first();
const opsButton = (page: Page) => page.getByRole('button', { name: 'フォルダー操作メニュー' });
const menuItem = (page: Page, name: string) => page.getByRole('menuitem', { name });

async function openApp(page: Page, path: string) {
  await mockLoggedInApi(page);
  await page.goto(path);
  await expect(mailRow(page, 1)).toBeVisible();
}

async function expectInsideViewport(page: Page, target: Locator) {
  await expect(target).toBeVisible();
  const box = (await target.boundingBox())!;
  const viewport = page.viewportSize()!;
  expect(box.x).toBeGreaterThanOrEqual(0);
  expect(box.y).toBeGreaterThanOrEqual(0);
  expect(box.x + box.width).toBeLessThanOrEqual(viewport.width);
  expect(box.y + box.height).toBeLessThanOrEqual(viewport.height);
}

test.describe('PC版のメニューとモーダル', () => {
  test.beforeEach(({ page }) => openApp(page, '/'));

  test('メニューを矢印キーで選んでも、背後のメールは開かない', async ({ page }) => {
    await opsButton(page).focus();
    await page.keyboard.press('Enter');
    await expect(menuItem(page, 'すべて既読にする')).toBeFocused();
    await page.keyboard.press('ArrowDown');
    await expect(menuItem(page, 'すべて未読にする')).toBeFocused();

    await page.keyboard.press('Escape');
    await expect(page.getByRole('menu')).toHaveCount(0);
    await expect(opsButton(page)).toBeFocused();
    await expect(page.getByRole('button', { name: 'その他の操作' })).toHaveCount(0);
  });

  test('マウスでフォルダーを選んだ直後に、↓キーでメールを開ける', async ({ page }) => {
    await page.getByTitle('（クリックで切り替え）').click();
    await menuItem(page, 'Work').click();
    await expect(page.getByTitle('フォルダー: Work')).toBeVisible();
    await expect(page.getByRole('menu')).toHaveCount(0);
    await expect(mailRow(page, 1)).toBeVisible();

    await page.keyboard.press('ArrowDown');
    await expect(page.getByRole('button', { name: 'その他の操作' })).toBeVisible();
    await expect(page.getByRole('menu')).toHaveCount(0);
  });

  test('右クリックメニューは外側のクリックで閉じる', async ({ page }) => {
    await mailRow(page, 2).click({ button: 'right' });
    const menu = page.getByRole('menu', { name: 'メール操作コンテキストメニュー' });
    await expectInsideViewport(page, menu);
    await page.mouse.click(900, 600);
    await expect(menu).toHaveCount(0);
  });

  test('本文をクリックするとメニューが閉じる', async ({ page }) => {
    await mailRow(page, 1).click();
    const body = page.frameLocator('iframe').getByText('本文');
    await expect(body).toBeVisible();
    await opsButton(page).click();
    await expect(page.getByRole('menu')).toBeVisible();
    await body.click();
    await expect(page.getByRole('menu')).toHaveCount(0);
  });

  test('モーダルはフォーカスを閉じ込め、背景クリックでは閉じず、Escape で閉じる', async ({ page }) => {
    const menuButton = page.getByRole('button', { name: 'アカウント・メニューを開閉' });
    await menuButton.focus();
    await page.keyboard.press('Enter');
    await expect(menuItem(page, 'アカウント設定')).toBeFocused();
    await page.keyboard.press('End');
    await expect(menuItem(page, 'IMAPメールについて')).toBeFocused();
    await page.keyboard.press('Enter');

    const dialog = page.getByRole('dialog');
    await expect(dialog).toBeFocused();
    const focusedInDialog = () => dialog.evaluate((el) => el.contains(document.activeElement));
    for (let i = 0; i < 8; i++) {
      await page.keyboard.press('Tab');
      await expect.poll(focusedInDialog).toBe(true);
    }
    await page.mouse.click(5, 300);
    await expect(dialog).toBeVisible();

    await page.keyboard.press('Escape');
    await expect(dialog).toHaveCount(0);
    await expect(menuButton).toBeFocused();
  });

  test('重なった画面で Escape を押すと、手前だけが閉じる', async ({ page }) => {
    await opsButton(page).click();
    await menuItem(page, '振り分け設定...').click();
    const dialogs = page.getByRole('dialog');
    await expect(dialogs).toHaveCount(1);

    await page.getByRole('button', { name: 'XMLメニュー' }).click();
    await expect(page.getByRole('menu')).toBeVisible();
    await page.keyboard.press('Escape');
    await expect(page.getByRole('menu')).toHaveCount(0);
    await expect(dialogs).toHaveCount(1);

    await page.getByRole('button', { name: 'ルール追加' }).click();
    const editor = page.locator('[aria-labelledby="sort-rule-edit-modal-title"]');
    await expect(editor).toBeVisible();
    await page.keyboard.press('Escape');
    await expect(editor).toHaveCount(0);
    await expect(page.locator('[aria-labelledby="sort-rule-modal-title"]')).toBeVisible();
  });

  test('複数削除に失敗したら失敗と表示し、メールを一覧に戻す', async ({ page }) => {
    await page.route('**/api/messages/batch-delete', (route) =>
      route.fulfill({ status: 500, json: { error: 'IMAPエラー' } })
    );
    for (const n of [1, 2]) await page.locator('.avatar-checkbox-container').nth(n - 1).click();
    await page.getByRole('button', { name: 'ごみ箱へ移動' }).first().click();
    await page.getByRole('button', { name: '削除する' }).click();

    const dialog = page.getByRole('dialog', { name: 'メールをごみ箱へ移動できませんでした' });
    await expect(dialog).toBeVisible();
    await dialog.getByRole('button', { name: '閉じる' }).click();
    await expect(mailRow(page, 1)).toBeVisible();
    await expect(mailRow(page, 2)).toBeVisible();
  });
});

test.describe('スマホ版のメニューとモーダル', () => {
  test.use({ viewport: { width: 390, height: 844 }, hasTouch: true });
  test.beforeEach(({ page }) => openApp(page, '/mobile/'));

  for (const name of ['フォルダー操作メニュー', 'アカウント・メニューを開閉']) {
    test(`「${name}」が画面内に収まる`, async ({ page }) => {
      await page.getByRole('button', { name }).tap();
      await expectInsideViewport(page, page.getByRole('menu'));
    });
  }

  test('メニューからモーダルを開いて閉じられる', async ({ page }) => {
    await opsButton(page).tap();
    await menuItem(page, '新規フォルダー作成...').tap();
    const dialog = page.getByRole('dialog');
    await expectInsideViewport(page, dialog);
    await dialog.getByRole('button', { name: 'キャンセル' }).tap();
    await expect(dialog).toHaveCount(0);
  });
});
