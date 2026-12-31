import { expect, test, type Locator, type Page } from '@playwright/test';
import { mockLoggedInApi } from './mockApi';

const mailRow = (page: Page, n: number) => page.getByText(`件名${n}`, { exact: true }).first();
const opsButton = (page: Page) => page.getByRole('button', { name: 'フォルダー操作メニュー' });
const accountMenuButton = (page: Page) => page.getByRole('button', { name: 'アカウント・メニューを開閉' });
const menuItem = (page: Page, name: string) => page.getByRole('menuitem', { name });

async function openApp(page: Page, path: string) {
  await mockLoggedInApi(page);
  await page.goto(path);
  await expect(mailRow(page, 1)).toBeVisible();
}

async function chooseTarget(page: Page, label: string, option: string) {
  await page.getByRole('combobox', { name: label, exact: true }).click();
  await page.getByRole('option', { name: option }).click();
  await expect(page.getByRole('listbox')).toHaveCount(0);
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
    const menuButton = accountMenuButton(page);
    await menuButton.focus();
    await page.keyboard.press('Enter');
    await expect(menuItem(page, 'アカウント設定')).toBeFocused();
    await page.keyboard.press('End');
    await expect(menuItem(page, 'アプリを再読み込み')).toBeFocused();
    await menuItem(page, 'アプリケーション情報').click();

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
    await accountMenuButton(page).click();
    await menuItem(page, '振り分け設定').click();
    const dialogs = page.getByRole('dialog');
    await expect(dialogs).toHaveCount(1);

    await page.getByRole('button', { name: 'XMLメニュー' }).click();
    await expect(page.getByRole('menu')).toBeVisible();
    await page.keyboard.press('Escape');
    await expect(page.getByRole('menu')).toHaveCount(0);
    await expect(dialogs).toHaveCount(1);

    await page.getByRole('tab', { name: 'フォルダーから追加' }).click();
    await chooseTarget(page, 'gmail.comの振り分け先', 'Work');

    await page.getByRole('combobox', { name: 'gmail.comの振り分け先', exact: true }).click();
    await expect(page.getByRole('listbox')).toBeVisible();
    await page.keyboard.press('Escape');
    await expect(page.getByRole('listbox')).toHaveCount(0);
    await expect(page.getByRole('dialog', { name: '変更の破棄' })).toHaveCount(0);

    await page.keyboard.press('Escape');
    const confirm = page.getByRole('dialog', { name: '変更の破棄' });
    await expect(confirm).toBeVisible();
    await page.keyboard.press('Escape');
    await expect(confirm).toHaveCount(0);
    await expect(page.getByRole('dialog', { name: '振り分け設定' })).toBeVisible();
  });

  test('振り分けは 1 件でも確認を出し、選んだ内容を送って、動いたメールだけを一覧から消す', async ({ page }) => {
    const bodies: unknown[] = [];
    await page.route('**/api/messages/batch-dispatch', (route) => {
      const body = route.request().postDataJSON();
      bodies.push(body);
      const moved = body.includeFlagged;
      return route.fulfill({
        json: {
          success: true,
          totalProcessed: 1,
          movedCount: moved ? 1 : 0,
          skippedCount: moved ? 0 : 1,
          destinations: moved ? { Archive: 1 } : {},
          results: [{ uid: 101, targetFolder: moved ? 'Archive' : '', status: moved ? 'MOVED' : 'SKIPPED', destUid: null }],
        },
      });
    });
    const dispatch = async (includeFlagged: boolean) => {
      await page.getByRole('button', { name: '振り分け', exact: true }).first().click();
      const dialog = page.getByRole('dialog');
      await expect(dialog.getByText('振り分け先が未設定のメールは「Archive」へ振り分けます。')).toBeVisible();
      const checkbox = dialog.getByLabel('フラグ付きのメールは振り分けない');
      await expect(checkbox).toBeChecked();
      if (includeFlagged) {
        await checkbox.uncheck();
      }
      await dialog.getByRole('button', { name: '振り分ける' }).click();
      await dialog.getByRole('button', { name: '閉じる' }).click();
    };

    await page.locator('.avatar-checkbox-container').first().click();
    await dispatch(false);
    await expect(mailRow(page, 1)).toBeVisible();

    await dispatch(true);
    await expect(mailRow(page, 1)).toHaveCount(0);
    expect(bodies).toEqual([
      { folder: 'INBOX', uids: [101], includeFlagged: false },
      { folder: 'INBOX', uids: [101], includeFlagged: true },
    ]);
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

  test('振り分け設定で、ドメインとその中の例外をモーダルに入力して追加できる', async ({ page }) => {
    await accountMenuButton(page).tap();
    await menuItem(page, '振り分け設定').tap();
    const add = async (text: string) => {
      await page.getByRole('button', { name: '差出人を追加する...' }).tap();
      const dialog = page.getByRole('dialog', { name: '差出人の追加' });
      await expectInsideViewport(page, dialog);
      await expect(dialog.getByRole('textbox')).toBeFocused();
      await dialog.getByRole('textbox').fill(text);
      await dialog.getByRole('button', { name: '追加' }).tap();
      await expect(dialog).toHaveCount(0);
      await expect(target(text)).toBeFocused();
      await expectInsideViewport(page, target(text));
    };
    const target = (name: string) => page.getByRole('combobox', { name: `${name}の振り分け先`, exact: true });

    await add('shop.example');
    await chooseTarget(page, 'shop.exampleの振り分け先', 'Work');
    await add('mail.shop.example');
    await expect(target('mail.shop.example')).toContainText('（Work）');
    await add('news@mail.shop.example');
    await chooseTarget(page, 'news@mail.shop.exampleの振り分け先', 'Work');
    await add('info@mail.shop.example');
  });

  test('振り分け設定は、アドレスまで開いても選択欄が画面からはみ出さない', async ({ page }) => {
    await accountMenuButton(page).tap();
    await menuItem(page, '振り分け設定').tap();
    const folderTab = page.getByRole('tab', { name: 'フォルダーから追加' });
    await expectInsideViewport(page, folderTab);
    await folderTab.tap();
    await page.getByRole('button', { name: 'shop.example の中を表示', exact: true }).tap();
    await page.getByRole('button', { name: 'mail.shop.example の中を表示' }).tap();
    const target = page.getByRole('combobox', { name: 'news@mail.shop.exampleの振り分け先' });
    await expectInsideViewport(page, target);
    await target.tap();
    await expectInsideViewport(page, page.getByRole('listbox'));
  });
});

test.describe('ごみ箱', () => {
  for (const { name, path, viewport } of [
    { name: 'PC版', path: '/', viewport: { width: 1280, height: 720 } },
    { name: 'スマホ版', path: '/mobile/', viewport: { width: 390, height: 844 } },
  ]) {
    test(`${name}では、移動はできるが削除はできない`, async ({ page }) => {
      const deleteButton = page.getByRole('button', { name: 'ごみ箱へ移動' });
      const moveButton = page.getByRole('button', { name: 'フォルダーへ移動' });
      await page.setViewportSize(viewport);
      await openApp(page, path);
      await expect(deleteButton.first()).toBeVisible();

      await page.goto(`${path}?folder=Trash`);
      await expect(moveButton.first()).toBeVisible();
      await expect(deleteButton).toHaveCount(0);

      await mailRow(page, 1).click();
      await expect(page.getByRole('button', { name: 'その他の操作' })).toBeVisible();
      await expect(moveButton.last()).toBeVisible();
      await expect(deleteButton).toHaveCount(0);
    });
  }

  test('右クリックメニューに削除を出さない', async ({ page }) => {
    await mockLoggedInApi(page);
    await page.goto('/?folder=Trash');
    await expect(page.getByRole('button', { name: 'ごみ箱へ移動' })).toHaveCount(0);
    await mailRow(page, 2).click({ button: 'right' });
    await expect(menuItem(page, '別フォルダーに移動...')).toBeVisible();
    await expect(menuItem(page, 'ごみ箱へ移動')).toHaveCount(0);
  });
});

test.describe('新着の帯', () => {
  const banner = (page: Page) => page.getByRole('status').filter({ hasText: '届いています' });

  for (const { name, path, viewport } of [
    { name: 'PC版', path: '/', viewport: { width: 1280, height: 720 } },
    { name: 'スマホ版', path: '/mobile/', viewport: { width: 390, height: 844 } },
  ]) {
    test(`${name}で、開いたときに件数を表示し、閉じられる`, async ({ page }) => {
      await page.setViewportSize(viewport);
      await mockLoggedInApi(page, 12);
      await page.goto(path);

      await expect(banner(page)).toContainText('前回の確認の後に、未読が 12 件届いています');
      await expectInsideViewport(page, banner(page));
      await expect(mailRow(page, 1)).toBeVisible();

      await page.getByRole('button', { name: '新着の知らせを閉じる' }).click();
      await expect(banner(page)).toHaveCount(0);
    });
  }

  test('2 ページ目で更新しても知らせは消えず、「表示」で 1 ページ目を開く', async ({ page }) => {
    await mockLoggedInApi(page, 2);
    await page.goto('/');
    await expect(banner(page)).toContainText('未読が 2 件');

    await page.getByTitle('次の50件').click();
    await expect(page.getByTitle('前の50件')).toBeEnabled();
    await page.getByTitle('メール一覧・フォルダー通数を更新').click();

    const notice = page.getByRole('status').filter({ hasText: '新着メールが 4 件あります' });
    await notice.getByRole('button', { name: '表示' }).click();
    await expect(page.getByTitle('前の50件')).toBeDisabled();
    await expect(banner(page)).toContainText('未読が 2 件');
  });

  test('ほかのフォルダーを開いているときは、「表示」で受信箱を開く', async ({ page }) => {
    await mockLoggedInApi(page, 2);
    await page.goto('/?folder=Work');

    const notice = page.getByRole('status').filter({ hasText: '新着メールが 2 件あります' });
    await notice.getByRole('button', { name: '表示' }).click();
    await expect(page.getByTitle('フォルダー: 受信箱')).toBeVisible();
    await expect(notice).toHaveCount(0);
  });
});
