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

const unreadDots = (page: Page) => page.getByRole('img', { name: '未読' });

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

  test('一覧ツールバーは、幅に応じて文字を出し、件数が長くてもページ移動のボタンを切らない', async ({ page }) => {
    const bar = page.locator('.panel-sub-toolbar');
    const labels = bar.locator('.toolbar-action-label').filter({ visible: true });
    await bar.getByText('すべて選択').click();
    for (const [width, expected] of [
      [380, []],
      [410, ['振り分け']],
      [480, ['振り分け', '移動', '削除']],
    ] as const) {
      await page.evaluate((w) => {
        document.querySelector<HTMLElement>('.mail-list-panel')!.style.width = `${w}px`;
        document.querySelector('.count-badge')!.textContent = '1201-1250/12345';
      }, width);
      await expect(labels).toHaveText([...expected]);
      const [next, box] = [await page.getByTitle('次の50件').boundingBox(), await bar.boundingBox()];
      expect(next!.x + next!.width).toBeLessThanOrEqual(box!.x + box!.width + 0.5);
    }
  });

  test('一覧ツールバーは、選択したときだけ操作ボタンを出し、一覧の位置は動かさない', async ({ page }) => {
    const bar = page.locator('.panel-sub-toolbar');
    const actions = bar.getByRole('button', { name: /^(振り分け|フォルダーへ移動|ごみ箱へ移動)$/ });
    const firstRow = page.locator('.mail-item').first();
    const rowY = (await firstRow.boundingBox())!.y;
    await expect(actions).toHaveCount(0);

    await bar.getByText('すべて選択').click();
    await expect(actions).toHaveCount(3);
    await expect(bar.getByText('5件選択中')).toBeVisible();
    await page.evaluate(() => document.documentElement.setAttribute('data-font-size', 'large'));
    expect(await bar.getByText('5件選択中').evaluate((el) => el.scrollWidth <= el.clientWidth)).toBe(true);
    await page.evaluate(() => document.documentElement.setAttribute('data-font-size', 'medium'));
    await expect(bar.getByText('すべて選択')).toHaveCount(0);
    expect((await firstRow.boundingBox())!.y).toBe(rowY);

    await bar.getByRole('checkbox').click();
    await expect(actions).toHaveCount(0);
    expect((await firstRow.boundingBox())!.y).toBe(rowY);

    // メールを開くと 1 件選択になるが、読んでいる間は一覧の範囲を出したままにする
    await mailRow(page, 1).click();
    await expect(actions).toHaveCount(3);
    await expect(bar.getByText('1-5/10')).toBeVisible();
  });

  test('画面切替モードの戻るボタンは、フォルダー名と、一覧にまだない新着を示す', async ({ page }) => {
    await mockLoggedInApi(page, 2);
    await page.evaluate(() => localStorage.setItem('mail_viewer_layout_mode', 'single'));
    await page.goto('/?folder=Work');
    await expect(page.getByRole('status').filter({ hasText: '新着 2 件' })).toBeVisible();
    await mailRow(page, 1).click();

    const back = page.getByRole('button', { name: 'Workへ戻る（新着 2 件）' });
    await expect(back).toContainText('Workへ戻る');
    await expect(back.locator('.notice-dot')).toBeVisible();
    await back.click();
    await expect(mailRow(page, 2)).toBeVisible();
    await expect(back).toHaveCount(0);
  });

  test('右クリックメニューは外側のクリックで閉じる', async ({ page }) => {
    await mailRow(page, 2).click({ button: 'right' });
    const menu = page.getByRole('menu', { name: 'メール操作コンテキストメニュー' });
    await expectInsideViewport(page, menu);
    await page.mouse.click(900, 600);
    await expect(menu).toHaveCount(0);
  });

  test('未読のメールだけに点を付け、開くと消える', async ({ page }) => {
    await expect(unreadDots(page)).toHaveCount(2);
    await mailRow(page, 1).click();
    await expect(unreadDots(page)).toHaveCount(1);
  });

  test('アイコン上下や差出人・件名との隙間をクリックすると詳細を開かず選択を切り替える', async ({ page }) => {
    const row = page.locator('.mail-item').first();
    const selectArea = row.locator('.avatar-checkbox-container');
    const contentArea = row.locator('.mail-item-body');
    const rowBox = (await row.boundingBox())!;
    const selectBox = (await selectArea.boundingBox())!;
    const contentBox = (await contentArea.boundingBox())!;

    expect(Math.abs(selectBox.x - rowBox.x)).toBeLessThanOrEqual(0.5);
    expect(Math.abs(selectBox.y - contentBox.y)).toBeLessThanOrEqual(1);
    expect(Math.abs(selectBox.height - contentBox.height)).toBeLessThanOrEqual(1);
    expect(Math.abs(selectBox.x + selectBox.width - contentBox.x)).toBeLessThanOrEqual(1);

    // 行の左端（3px ライン上）をクリック -> 選択される（詳細は開かない）
    await page.mouse.click(rowBox.x + 1, rowBox.y + rowBox.height / 2);
    await expect(selectArea).toHaveAttribute('aria-checked', 'true');
    await expect(page.frameLocator('iframe').getByText('本文')).toHaveCount(0);

    // アイコン下側の余白をクリック -> 選択解除される（詳細は開かない）
    await page.mouse.click(selectBox.x + 20, selectBox.y + selectBox.height - 2);
    await expect(selectArea).toHaveAttribute('aria-checked', 'false');
    await expect(page.frameLocator('iframe').getByText('本文')).toHaveCount(0);

    // アイコンと差出人・件名の間の余白をクリック -> 選択される（詳細は開かない）
    await page.mouse.click(contentBox.x - 2, selectBox.y + 4);
    await expect(selectArea).toHaveAttribute('aria-checked', 'true');
    await expect(page.frameLocator('iframe').getByText('本文')).toHaveCount(0);

    // 差出人・件名をクリック -> 詳細が開く
    await mailRow(page, 1).click();
    await expect(page.frameLocator('iframe').getByText('本文')).toBeVisible();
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
    await expect(menuItem(page, 'アプリを再読み込み')).toHaveCount(0);
    await page.keyboard.press('End');
    await expect(menuItem(page, 'アプリケーション情報')).toBeFocused();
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

  test('PWAのstandalone表示時は「キャッシュクリアして更新」の下に「アプリを再読み込み」を表示する', async ({ page }) => {
    await page.addInitScript(() => {
      Object.defineProperty(navigator, 'standalone', { value: true, configurable: true });
    });
    await openApp(page, '/');
    await accountMenuButton(page).click();
    await expect(menuItem(page, 'アプリを再読み込み')).toBeVisible();
    const menuLabels = await page.getByRole('menuitem').allInnerTexts();
    expect(menuLabels.indexOf('アプリを再読み込み')).toBe(menuLabels.indexOf('キャッシュクリアして更新') + 1);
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

  test('複数件の振り分けは確認を出し、選んだ内容を送って、動いたメールだけを一覧から消す', async ({ page }) => {
    const bodies: unknown[] = [];
    await page.route('**/api/messages/batch-dispatch', (route) => {
      const body = route.request().postDataJSON();
      bodies.push(body);
      const moved = body.includeFlagged;
      return route.fulfill({
        json: {
          success: true,
          totalProcessed: 2,
          movedCount: moved ? 2 : 0,
          skippedCount: moved ? 0 : 2,
          destinations: moved ? { Archive: 2 } : {},
          results: body.uids.map((uid: number) => ({
            uid,
            targetFolder: moved ? 'Archive' : '',
            status: moved ? 'MOVED' : 'SKIPPED',
            destUid: null,
          })),
        },
      });
    });
    const dispatch = async (includeFlagged: boolean) => {
      await page.getByRole('button', { name: '振り分け', exact: true }).first().click();
      const dialog = page.getByRole('dialog');
      await expect(dialog.getByText('振り分け先が未設定のメールは「Archive」へ振り分けます。')).toBeVisible();
      const checkbox = dialog.getByLabel('フラグ付きは振り分けない');
      await expect(checkbox).not.toBeChecked();
      if (!includeFlagged) {
        await checkbox.check();
      }
      await dialog.getByRole('button', { name: '振り分ける' }).click();
      await dialog.getByRole('button', { name: '閉じる' }).click();
    };

    for (const n of [0, 1]) await page.locator('.avatar-checkbox-container').nth(n).click();
    await dispatch(false);
    await expect(mailRow(page, 1)).toBeVisible();

    await dispatch(true);
    await expect(mailRow(page, 1)).toHaveCount(0);
    expect(bodies).toEqual([
      { folder: 'INBOX', uids: [101, 102], includeFlagged: false },
      { folder: 'INBOX', uids: [101, 102], includeFlagged: true },
    ]);
  });

  test('開いている 1 件の振り分けは確認を出さず、応答を待たずに一覧から消して次のメールを開く', async ({ page }) => {
    let body: unknown;
    let respond = () => {};
    const responded = new Promise<void>((resolve) => (respond = resolve));
    await page.route('**/api/messages/batch-dispatch', async (route) => {
      body = route.request().postDataJSON();
      await responded;
      return route.fulfill({
        json: {
          success: true,
          totalProcessed: 1,
          movedCount: 1,
          skippedCount: 0,
          destinations: { Work: 1 },
          results: [{ uid: 101, targetFolder: 'Work', status: 'MOVED', destUid: null }],
        },
      });
    });
    await mailRow(page, 1).click();
    const nextBody = page.waitForRequest('**/api/messages/102?*');
    await page.getByRole('button', { name: '振り分け', exact: true }).first().click();
    await nextBody;
    await expect(page.getByRole('heading', { name: '件名2', exact: true })).toBeVisible();
    await expect(mailRow(page, 1)).toHaveCount(0);
    respond();
    await expect(page.getByText('1通のメールを「Work」へ振り分けました')).toBeVisible();
    await expect(page.getByRole('dialog')).toHaveCount(0);
    expect(body).toEqual({ folder: 'INBOX', uids: [101], includeFlagged: true });
  });

  test('振り分けの確認から設定を開き、保存しても選んだメールは選ばれたまま', async ({ page }) => {
    await page.route('**/api/sort-rules', (route) =>
      route.request().method() === 'PUT'
        ? route.fulfill({ json: { ...route.request().postDataJSON(), maxRules: 300 } })
        : route.fallback()
    );
    for (const n of [0, 1]) await page.locator('.avatar-checkbox-container').nth(n).click();
    const dispatchButton = page.getByRole('button', { name: '振り分け', exact: true }).first();
    await dispatchButton.click();
    await page.getByRole('button', { name: '振り分け設定を開く' }).click();

    const settings = page.getByRole('dialog', { name: '振り分け設定' });
    await expect(settings).toBeVisible();
    await expect(page.getByRole('dialog')).toHaveCount(1);
    await expect.poll(() => settings.evaluate((el) => el.contains(document.activeElement))).toBe(true);

    await page.getByRole('tab', { name: 'フォルダーから追加' }).click();
    await chooseTarget(page, 'gmail.comの振り分け先', 'Work');
    const reloaded = page.waitForResponse('**/api/messages/stream*');
    await settings.getByRole('button', { name: '保存', exact: true }).click();
    await reloaded;
    await expect(mailRow(page, 1)).toBeVisible();

    await dispatchButton.click();
    await expect(page.getByText('選択した 2 件のメールを振り分けますか？')).toBeVisible();
  });

  test('振り分けの確認から設定を開き、「保存後に選択分を振り分け」で選択した件数の確認に戻る', async ({ page }) => {
    await page.route('**/api/sort-rules', (route) =>
      route.request().method() === 'PUT'
        ? route.fulfill({ json: { ...route.request().postDataJSON(), maxRules: 300 } })
        : route.fallback()
    );
    for (const n of [0, 1]) await page.locator('.avatar-checkbox-container').nth(n).click();
    await page.getByRole('button', { name: '振り分け', exact: true }).first().click();
    await page.getByRole('button', { name: '振り分け設定を開く' }).click();

    const settings = page.getByRole('dialog', { name: '振り分け設定' });
    await settings.getByLabel('保存後に選択分を振り分け').check();
    await settings.getByRole('button', { name: '保存' }).click();
    await expect(page.getByText('選択した 2 件のメールを振り分けますか？')).toBeVisible();
  });

  test('振り分け先が今のフォルダーのメールは、送らずに一覧に残す', async ({ page }) => {
    await mailRow(page, 4).click();
    await page.getByRole('button', { name: '振り分け', exact: true }).first().click();
    await expect(page.getByText('振り分け先が今のフォルダーのため、移動しませんでした')).toBeVisible();
    await expect(mailRow(page, 4)).toBeVisible();
  });

  for (const [button, api, message] of [
    ['ごみ箱へ移動', 'batch-delete', '2通のメールをごみ箱へ移動しました'],
    ['振り分け', 'batch-dispatch', '2通のメールを「Work」へ振り分けました'],
  ]) {
    test(`「${button}」を連打すると、通過したメールの本文は取得せず、まとめて 1 回で送る`, async ({ page }) => {
      await page.route(`**/api/messages/${api}`, (route) =>
        route.fulfill({ json: { success: true, movedCount: 2, destinations: { Work: 2 }, results: [] } })
      );
      await mailRow(page, 1).click();
      await expect(page.frameLocator('iframe').getByText('本文')).toBeVisible();
      const requests: string[] = [];
      page.on('request', (r) => requests.push(new URL(r.url()).pathname.split('/').pop()!));

      await page.getByRole('button', { name: button, exact: true }).first().dblclick();
      await expect(mailRow(page, 2)).toHaveCount(0);
      await expect(page.getByText(message)).toBeVisible();
      expect(requests.filter((name) => /^\d+$|^batch-/.test(name))).toEqual(['103', api]);
    });
  }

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

  test('未読のメールだけに点を付ける', async ({ page }) => {
    await expect(unreadDots(page)).toHaveCount(2);
  });

  test('アイコン上下や差出人・件名との隙間をタップすると詳細を開かず選択を切り替える', async ({ page }) => {
    const card = page.locator('.mobile-mail-card').first();
    const selectArea = card.locator('.avatar-checkbox-container');
    const contentArea = card.locator('.mobile-mail-content');
    await expect(card).toHaveClass(/auth-bg-/);
    const cardBox = (await card.boundingBox())!;
    const selectBox = (await selectArea.boundingBox())!;
    const contentBox = (await contentArea.boundingBox())!;

    expect(Math.abs(selectBox.x - cardBox.x)).toBeLessThanOrEqual(0.5);
    expect(Math.abs(selectBox.y - contentBox.y)).toBeLessThanOrEqual(1);
    expect(Math.abs(selectBox.height - contentBox.height)).toBeLessThanOrEqual(1);
    expect(Math.abs(selectBox.x + selectBox.width - contentBox.x)).toBeLessThanOrEqual(1);

    // カードの左端（4px ライン上）をタップ -> 選択される（詳細は開かない）
    await page.touchscreen.tap(cardBox.x + 1, cardBox.y + cardBox.height / 2);
    await expect(selectArea).toHaveAttribute('aria-checked', 'true');
    await expect(page.getByRole('heading', { name: '件名1', exact: true })).toHaveCount(0);

    // アイコン下側の余白をタップ -> 選択解除される（詳細は開かない）
    await page.touchscreen.tap(selectBox.x + 20, selectBox.y + selectBox.height - 2);
    await expect(selectArea).toHaveAttribute('aria-checked', 'false');
    await expect(page.getByRole('heading', { name: '件名1', exact: true })).toHaveCount(0);

    // アイコンと差出人・件名の間の余白をタップ -> 選択される（詳細は開かない）
    await page.touchscreen.tap(contentBox.x - 2, selectBox.y + 4);
    await expect(selectArea).toHaveAttribute('aria-checked', 'true');
    await expect(page.getByRole('heading', { name: '件名1', exact: true })).toHaveCount(0);

    // 差出人・件名をタップ -> 詳細が開く
    await mailRow(page, 1).tap();
    await expect(page.getByRole('heading', { name: '件名1', exact: true })).toBeVisible();
  });

  for (const fontSize of ['small', 'medium', 'large']) {
    test(`文字サイズ ${fontSize} の一覧ツールバーは、選択したときだけ操作ボタンを出し、一覧の位置は動かさない`, async ({ page }) => {
      await page.setViewportSize({ width: 320, height: 640 });
      await page.evaluate((size) => document.documentElement.setAttribute('data-font-size', size), fontSize);
      const toolbar = page.locator('.mobile-toolbar');
      const firstCard = page.locator('.mobile-mail-card').first();
      const checkbox = toolbar.getByRole('checkbox');
      const cardY = (await firstCard.boundingBox())!.y;
      await expect(toolbar.getByRole('button')).toHaveCount(0);

      await toolbar.getByText('すべて選択').tap();
      await expect(checkbox).toBeChecked();
      await expect(toolbar.getByText('すべて選択')).toHaveCount(0);
      for (const name of ['振り分け', 'フォルダーへ移動', 'ごみ箱へ移動']) {
        await expectInsideViewport(page, toolbar.getByRole('button', { name }));
      }
      await expectInsideViewport(page, toolbar.getByText('5件選択中'));
      // 操作ボタンの文字が出る幅でも、件数が右端からはみ出さない
      for (const width of [365, 380, 395]) {
        await page.setViewportSize({ width, height: 640 });
        await expectInsideViewport(page, toolbar.getByText('5件選択中'));
      }
      await page.setViewportSize({ width: 320, height: 640 });
      expect((await firstCard.boundingBox())!.y).toBe(cardY);

      await checkbox.tap();
      await expect(toolbar.getByText('すべて選択')).toBeVisible();
      await expect(toolbar.getByRole('button')).toHaveCount(0);
      expect((await firstCard.boundingBox())!.y).toBe(cardY);
    });
  }

  test('フラグは周りの余白をタップしても切り替わり、詳細は開かない', async ({ page }) => {
    const sent: unknown[] = [];
    await page.route('**/api/messages/batch-flagged', (route) => {
      sent.push(route.request().postDataJSON());
      return route.fulfill({ json: {} });
    });
    const card = page.locator('.mobile-mail-card').first();
    const flag = card.locator('.list-star-btn');
    const cardBox = (await card.boundingBox())!;
    const flagBox = (await flag.boundingBox())!;

    await page.touchscreen.tap(cardBox.x + cardBox.width - 3, flagBox.y + flagBox.height + 10);
    await expect(flag).toHaveAccessibleName('フラグを外す');
    await page.touchscreen.tap(flagBox.x - 8, flagBox.y - 5);
    await expect(flag).toHaveAccessibleName('フラグをつける');
    await expect
      .poll(() => sent)
      .toEqual([
        { folder: 'INBOX', uids: [101], flagged: true },
        { folder: 'INBOX', uids: [101], flagged: false },
      ]);
    await expect(page.getByRole('button', { name: 'その他の操作' })).toHaveCount(0);
  });

  test('詳細の戻るボタンはフォルダー名を示し、長い名前でも画面内に収まる', async ({ page }) => {
    await page.setViewportSize({ width: 320, height: 640 });
    await mailRow(page, 1).tap();
    const back = page.getByRole('button', { name: 'へ戻る' });
    await expect(back).toContainText('受信箱');
    await back.getByText('受信箱', { exact: true }).evaluate((el) => {
      el.textContent = 'とても長い名前のフォルダー'.repeat(4);
    });
    await expectInsideViewport(page, back);
    await expectInsideViewport(page, accountMenuButton(page));
    const [backBox, suffixBox] = [await back.boundingBox(), await back.getByText('へ戻る', { exact: true }).boundingBox()];
    expect(suffixBox!.x + suffixBox!.width).toBeLessThanOrEqual(backBox!.x + backBox!.width);
    await back.tap();
    await expect(page.getByRole('button', { name: '検索' })).toBeVisible();
  });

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
      await page.getByTitle('すべて選択 / 解除').check();
      await expect(deleteButton.first()).toBeVisible();

      await page.goto(`${path}?folder=Trash`);
      await expect(mailRow(page, 1)).toBeVisible();
      await page.getByTitle('すべて選択 / 解除').check();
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
  const banner = (page: Page) => page.getByRole('status').filter({ hasText: '新しい未読' });

  for (const { name, path, viewport } of [
    { name: 'PC版', path: '/', viewport: { width: 1280, height: 720 } },
    { name: 'スマホ版', path: '/mobile/', viewport: { width: 390, height: 844 } },
  ]) {
    test(`${name}で、開いたときに件数を表示し、閉じられる`, async ({ page }) => {
      await page.setViewportSize(viewport);
      await mockLoggedInApi(page, 12);
      await page.goto(path);

      await expect(banner(page)).toContainText('新しい未読 12 件');
      await expectInsideViewport(page, banner(page));
      await expect(mailRow(page, 1)).toBeVisible();

      await page.getByRole('button', { name: '新着の知らせを閉じる' }).click();
      await expect(banner(page)).toHaveCount(0);
    });
  }

  test('2 ページ目で更新しても知らせは消えず、「表示」で 1 ページ目を開く', async ({ page }) => {
    await mockLoggedInApi(page, 2);
    await page.goto('/');
    await expect(banner(page)).toContainText('新しい未読 2 件');

    await page.getByTitle('次の50件').click();
    await expect(page.getByTitle('前の50件')).toBeEnabled();
    await page.getByTitle('メール一覧・フォルダー通数を更新').click();

    const notice = page.getByRole('status').filter({ hasText: '新着 4 件' });
    await notice.getByRole('button', { name: '表示' }).click();
    await expect(page.getByTitle('前の50件')).toBeDisabled();
    await expect(banner(page)).toContainText('新しい未読 2 件');
  });

  test('ほかのフォルダーを開いているときは、「表示」で受信箱を開く', async ({ page }) => {
    await mockLoggedInApi(page, 2);
    await page.goto('/?folder=Work');

    const notice = page.getByRole('status').filter({ hasText: '新着 2 件' });
    await notice.getByRole('button', { name: '表示' }).click();
    await expect(page.getByTitle('フォルダー: 受信箱')).toBeVisible();
    await expect(notice).toHaveCount(0);
  });

  test('スマホ版の詳細では、一覧にまだない新着だけを戻るボタンの印で知らせる', async ({ page }) => {
    await page.setViewportSize({ width: 390, height: 844 });
    await mockLoggedInApi(page, 2);
    const backButton = page.getByRole('button', { name: 'へ戻る' });

    await page.goto('/mobile/?folder=Work');
    await expect(page.getByRole('status').filter({ hasText: '新着 2 件' })).toBeVisible();
    await mailRow(page, 1).click();
    await expect(backButton).toHaveAccessibleName('Workへ戻る（新着 2 件）');
    await expect(backButton.locator('.notice-dot')).toBeVisible();

    await page.goto('/mobile/');
    await expect(banner(page)).toBeVisible();
    await mailRow(page, 1).click();
    await expect(backButton).toHaveAccessibleName('受信箱へ戻る');
    await expect(backButton.locator('.notice-dot')).toHaveCount(0);
  });
});

test.describe('AI 診断', () => {
  for (const { name, path, viewport } of [
    { name: 'PC版', path: '/', viewport: { width: 1280, height: 720 } },
    { name: 'スマホ版', path: '/mobile/', viewport: { width: 390, height: 844 } },
  ]) {
    test(`${name}では、診断結果のバッジを残し、3点メニューから AI 診断を実行できる`, async ({ page }) => {
      await page.setViewportSize(viewport);
      await mockLoggedInApi(page);
      await page.route('**/api/status', (route) =>
        route.fulfill({
          json: {
            loggedIn: true,
            appLoggedIn: false,
            aiAnalysisEnabled: true,
            activeAccountId: 'a1',
            username: 'me@example.com',
            accounts: [{ id: 'a1', username: 'me@example.com', authType: 'PASSWORD', serverId: 'default' }],
            servers: [{ id: 'default', host: 'imap.example.com', port: 993, sslEnable: true }],
            oauthProviders: [],
            archiveFolderPatterns: 'Archive',
            folderPatterns: { archive: 'Archive' },
            dmarcSupportDate: '',
          },
        })
      );
      await page.route(/\/api\/messages\/101(?:\?|$)/, (route) =>
        route.fulfill({
          json: {
            uid: 101,
            folder: 'INBOX',
            subject: '件名1',
            from: '送信者1',
            to: 'me@example.com',
            seen: false,
            flagged: false,
            hasAttachment: false,
            hasOneClickUnsubscribe: false,
            fromCache: false,
            isSpam: false,
            htmlBody: '<p>本文</p>',
            textBody: '本文',
            attachments: [],
            receivedDate: '2026-12-24T03:00:00Z',
            aiAnalysisSummary: {
              phishingScore: 10,
              phishingRank: '安全',
              qualityScore: 85,
              qualityRank: '良',
            },
          },
        })
      );
      let analyzed = false;
      await page.route('**/api/messages/101/ai-analysis*', (route) => {
        analyzed = true;
        return route.fulfill({
          json: {
            advice: '安全なメールです',
            analyzedAt: '2027-01-01T00:00:00Z',
            appliedMode: 'standard',
            cached: false,
            model: 'test-model',
            phishingRank: '安全',
            phishingScore: 10,
            provider: 'gemini',
            qualityRank: '良',
            qualityReasons: ['読みやすい構成'],
            qualityScore: 85,
            securityReasons: ['DMARC 正常'],
          },
        });
      });

      await page.route('**/api/messages/101/ai-analysis/prompt*', (route) =>
        route.fulfill({
          json: { promptVersion: 'v1', systemPrompt: 'システム指示', userPrompt: 'メール本文' },
        })
      );

      await page.goto(path);
      await mailRow(page, 1).click();
      await expect(page.getByText('安全度 90 (安全)')).toBeVisible();
      await expect(page.getByRole('button', { name: 'AI 診断' })).toHaveCount(0);

      await page.getByRole('button', { name: 'その他の操作' }).click();
      const analysisRequest = page.waitForRequest(/\/api\/messages\/101\/ai-analysis/);
      await menuItem(page, 'AI 診断').click();
      await analysisRequest;
      expect(analyzed).toBe(true);
      const dialog = page.getByRole('dialog', { name: 'AI メール診断結果' });
      await expect(dialog).toBeVisible();

      await dialog.getByRole('button', { name: 'プロンプトを確認', exact: true }).click();
      await expect(dialog.getByText('システム指示')).toBeVisible();
      await expect(dialog.getByRole('button', { name: 'コピー', exact: true })).toHaveCount(2);
      await dialog.getByRole('button', { name: 'プロンプトを隠す', exact: true }).click();
      await expect(dialog.getByText('システム指示')).toHaveCount(0);
    });

    test(`${name}の一覧では、AI 診断スコアバーを日時の左に表示する`, async ({ page }) => {
      await page.setViewportSize(viewport);
      await mockLoggedInApi(page);
      const sse = (event: string, data: unknown) => `event: ${event}\ndata: ${JSON.stringify(data)}\n\n`;
      await page.route('**/api/messages/stream*', (route) =>
        route.fulfill({
          contentType: 'text/event-stream',
          body:
            sse('meta', {
              page: 1,
              size: 5,
              totalMessages: 2,
              totalPages: 1,
              folderTotalMessages: 2,
              hasNext: false,
              hasPrevious: false,
              sortSupported: true,
            }) +
            sse('chunk', {
              chunkIndex: 0,
              emails: [
                {
                  uid: 101,
                  subject: '件名1',
                  from: '送信者1',
                  to: 'me@example.com',
                  seen: false,
                  flagged: false,
                  hasAttachment: false,
                  hasOneClickUnsubscribe: false,
                  fromCache: false,
                  receivedDate: '2026-12-24T03:00:00Z',
                  aiAnalysisSummary: {
                    phishingScore: 10,
                    phishingRank: '安全',
                    qualityScore: 85,
                    qualityRank: '良',
                  },
                },
                {
                  uid: 102,
                  subject: '件名2',
                  from: '送信者2',
                  to: 'me@example.com',
                  seen: true,
                  flagged: false,
                  hasAttachment: false,
                  hasOneClickUnsubscribe: false,
                  fromCache: false,
                  receivedDate: '2026-12-24T02:00:00Z',
                },
              ],
            }) +
            sse('done', {}),
        })
      );

      await page.goto(path);
      const bars = page.getByLabel('AI 安全度 90、品質 85');
      const date = page.locator(path === '/mobile/' ? '.mobile-date' : '.mail-date').first();
      await expect(bars).toBeVisible();
      const barsBox = (await bars.boundingBox())!;
      const dateBox = (await date.boundingBox())!;
      expect(barsBox.x + barsBox.width).toBeLessThanOrEqual(dateBox.x);
      expect(Math.abs(barsBox.y + barsBox.height / 2 - (dateBox.y + dateBox.height / 2))).toBeLessThanOrEqual(4);

      if (path === '/') {
        await page.evaluate(() => {
          document.querySelector<HTMLElement>('.mail-list-panel')!.style.width = '700px';
        });
        const subjectBox = (await mailRow(page, 1).boundingBox())!;
        const wideBarsBox = (await bars.boundingBox())!;
        const wideDateBox = (await date.boundingBox())!;
        expect(subjectBox.x + subjectBox.width).toBeLessThanOrEqual(wideBarsBox.x);
        expect(wideBarsBox.x + wideBarsBox.width).toBeLessThanOrEqual(wideDateBox.x);
        expect(Math.abs(wideBarsBox.y + wideBarsBox.height / 2 - (wideDateBox.y + wideDateBox.height / 2))).toBeLessThanOrEqual(4);
      }
    });
  }
});

test.describe('配信停止', () => {
  for (const { name, path, viewport } of [
    { name: 'PC版', path: '/', viewport: { width: 1280, height: 720 } },
    { name: 'スマホ版', path: '/mobile/', viewport: { width: 390, height: 844 } },
  ]) {
    test(`${name}では、3点メニューから配信停止モーダルを開け、非対象メールでは表示しない`, async ({ page }) => {
      await page.setViewportSize(viewport);
      await mockLoggedInApi(page);
      await page.route(/\/api\/messages\/101(?:\?|$)/, (route) =>
        route.fulfill({
          json: {
            uid: 101,
            folder: 'INBOX',
            subject: '件名1',
            from: '送信者1',
            to: 'me@example.com',
            seen: false,
            flagged: false,
            hasAttachment: false,
            hasOneClickUnsubscribe: true,
            fromCache: false,
            isSpam: false,
            htmlBody: '<p>本文</p>',
            textBody: '本文',
            attachments: [],
            receivedDate: '2026-12-24T03:00:00Z',
            rawAllHeaders:
              'List-Unsubscribe: <https://example.com/unsubscribe?id=1>\r\n' +
              'List-Unsubscribe-Post: List-Unsubscribe=One-Click\r\n',
          },
        })
      );

      await page.goto(path);
      await mailRow(page, 1).click();
      await expect(page.getByRole('button', { name: 'その他の操作' })).toBeVisible();
      await expect(page.getByRole('button', { name: '配信停止' })).toHaveCount(0);

      await page.getByRole('button', { name: 'その他の操作' }).click();
      await menuItem(page, '配信停止').click();
      const dialog = page.getByRole('dialog', { name: '配信停止（未実装）' });
      await expect(dialog).toBeVisible();
      await expect(dialog.getByText('ワンクリック配信停止 (RFC 8058)')).toBeVisible();
      await expect(dialog.getByText('https://example.com/unsubscribe?id=1')).toBeVisible();
      await dialog.locator('.modal-footer').getByRole('button', { name: '閉じる' }).click();
      await expect(dialog).toHaveCount(0);

      if (path === '/mobile/') {
        await page.getByTitle('へ戻る').click();
      }
      await mailRow(page, 2).click();
      await expect(page.getByRole('heading', { name: '件名2', exact: true })).toBeVisible();
      await page.getByRole('button', { name: 'その他の操作' }).click();
      await expect(menuItem(page, 'eml ダウンロード')).toBeVisible();
      await expect(menuItem(page, '配信停止')).toHaveCount(0);
    });
  }
});

test.describe('メール詳細のヘッダー表示', () => {
  for (const { name, path, viewport } of [
    { name: 'PC版', path: '/', viewport: { width: 1280, height: 720 } },
    { name: 'スマホ版', path: '/mobile/', viewport: { width: 320, height: 720 } },
  ]) {
    test(`${name}では、「詳細」と全ヘッダーを文字のリンクで開閉できる`, async ({ page }) => {
      await page.setViewportSize(viewport);
      await mockLoggedInApi(page);
      await page.route(/\/api\/messages\/101(?:\?|$)/, (route) =>
        route.fulfill({
          json: {
            uid: 101,
            folder: 'INBOX',
            subject: '件名1',
            from: '送信者1',
            to: 'me@example.com',
            isSpam: false,
            htmlBody: '<p>本文</p>',
            textBody: '本文',
            attachments: [],
            receivedDate: '2026-12-24T03:00:00Z',
            rawAllHeaders: 'X-Test: header-value\r\n',
          },
        })
      );
      await page.goto(path);
      await mailRow(page, 1).click();

      const details = page.getByRole('button', { name: '詳細', exact: true });
      await expect(details).toHaveAttribute('aria-expanded', 'false');
      await expect(details).toHaveCSS('text-decoration-line', 'underline');
      // 押せる範囲は文字の幅だけにし、開閉しても隣のボタンは動かさない
      const fontSizePx = (el: Element) => parseFloat(getComputedStyle(el).fontSize);
      expect((await details.boundingBox())!.width).toBeLessThan((await details.evaluate(fontSizePx)) * 2.5);
      await details.click();
      const openHeaders = page.getByRole('button', { name: '全ヘッダーを開く' });
      await expect(openHeaders).toHaveText(/開く/);
      await expectInsideViewport(page, openHeaders);
      const copyHeaders = page.locator('.raw-headers-toolbar').getByRole('button', { name: 'コピー' });
      const copyX = (await copyHeaders.boundingBox())!.x;
      expect((await openHeaders.boundingBox())!.width).toBeLessThan((await openHeaders.evaluate(fontSizePx)) * 2.5);
      await openHeaders.click();
      await expect(page.getByText('header-value')).toBeVisible();
      expect((await copyHeaders.boundingBox())!.x).toBe(copyX);

      await page.getByRole('button', { name: '全ヘッダーを閉じる' }).click();
      await expect(page.getByText('header-value')).toHaveCount(0);
      await page.getByRole('button', { name: '閉じる', exact: true }).click();
      await expect(details).toBeVisible();
      await expect(openHeaders).toHaveCount(0);
    });
  }
});

test.describe('処理状況とアカウントの使用量', () => {
  for (const { name, path, viewport } of [
    { name: 'PC版', path: '/', viewport: { width: 1280, height: 720 } },
    { name: 'スマホ版', path: '/mobile/', viewport: { width: 320, height: 640 } },
  ]) {
    test(`${name}では、続いている通信だけを左下に知らせ、容量と総メール数はメニューに出す`, async ({ page }) => {
      await page.setViewportSize(viewport);
      await openApp(page, path);
      await expect(page.getByRole('contentinfo')).toHaveCount(0);
      await expect(page.getByText('準備完了')).toHaveCount(0);

      let finish = () => {};
      const finished = new Promise<void>((resolve) => (finish = resolve));
      await page.route('**/api/messages/batch-flagged', async (route) => {
        await finished;
        await route.fulfill({ json: {} });
      });
      await page.locator('.list-star-btn').first().click();
      const activity = page.getByText('スター状態を更新中...').locator('..');
      await expect(activity).toHaveCSS('opacity', '1');
      await expect(activity).toHaveCSS('pointer-events', 'none');
      await expectInsideViewport(page, activity);
      finish();
      await expect(activity).toHaveCount(0);

      await accountMenuButton(page).click();
      const activeAccount = page.getByRole('menuitem', { name: 'me@example.com' });
      await expectInsideViewport(page, activeAccount.getByTitle('メールボックスの使用容量'));
      await expect(activeAccount).toContainText('(40%)20件');
    });
  }
});
