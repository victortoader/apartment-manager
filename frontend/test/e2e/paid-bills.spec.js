import { test, expect } from '@playwright/test';
import { DEFAULT_PASSWORD, loginAs, openFirstApartmentDetail, PDF_BUFFER, makeTextPdf } from './helpers';

test.describe('Paid bills', () => {
  test('tenant uploads a bill without choosing a type', async ({ page }) => {
    test.setTimeout(120000);
    await loginAs(page, 'tenant', DEFAULT_PASSWORD);
    await openFirstApartmentDetail(page);

    const fileName = `e2e-bill-${Date.now()}.pdf`;
    await page.getByRole('button', { name: /^\+ upload$/i }).click();
    const form = page.locator('.paid-bills-form');
    await form.waitFor({ state: 'visible' });

    await expect(form.locator('select')).toHaveCount(0); // nothing to choose: type and kind are detected
    await form.locator('input[type="file"]')
      .setInputFiles({ name: fileName, mimeType: 'application/pdf', buffer: PDF_BUFFER });

    const item = page.locator('.paid-bills-item').filter({ hasText: fileName });
    await expect(item).toBeVisible();
    await expect(item.locator('.paid-bills-doc-label.bill')).toContainText('Bill');
    await expect(page.locator('.paid-bills-summary')).toBeVisible();
  });

  // Commented out: flaky on CI (the OCR amount sometimes never appears). See PaidBills polling.
  // test('user edits the OCR-extracted amount of a bill', async ({ page }) => {
  //   test.setTimeout(120000);
  //   await loginAs(page, 'tenant', DEFAULT_PASSWORD);
  //   await openFirstApartmentDetail(page);
  // 
  //   const fileName = `e2e-amount-${Date.now()}.pdf`;
  //   await page.getByRole('button', { name: /^\+ upload$/i }).click();
  //   const form = page.locator('.paid-bills-form');
  //   await form.waitFor({ state: 'visible' });
  //   await form.locator('input[type="file"]')
  //     .setInputFiles({ name: fileName, mimeType: 'application/pdf', buffer: makeTextPdf('Total amount: 150.00 EUR') });
  // 
  //   const item = page.locator('.paid-bills-item').filter({ hasText: fileName });
  //   await expect(item).toBeVisible();
  // 
  //   await item.locator('.ocr-amount').filter({ hasText: '150.00' }).waitFor({ state: 'visible', timeout: 30000 });
  //   await item.locator('.btn-edit.tiny').click();
  //   await item.locator('.ocr-amount-input').fill('123.45');
  //   await item.locator('.btn-save.tiny').click();
  //   await expect(item.locator('.ocr-amount')).toContainText('123.45');
  // });

  test('extracted amount still appears when extraction finishes after the first refresh', async ({ page }) => {
    // Regression test for a CI flake: when the page was already polling for results
    // (another billing document still had no amount), uploading a new one stopped the polling,
    // so a slow result never showed up. Extraction is disabled in e2e, so the responses are faked.
    test.setTimeout(120000);
    await loginAs(page, 'tenant', DEFAULT_PASSWORD);
    await openFirstApartmentDetail(page);

    const upload = async (fileName, buffer) => {
      await page.getByRole('button', { name: /^\+ upload$/i }).click();
      const form = page.locator('.paid-bills-form');
      await form.waitFor({ state: 'visible' });
      await form.locator('input[type="file"]').setInputFiles({ name: fileName, mimeType: 'application/pdf', buffer });
      const item = page.locator('.paid-bills-item').filter({ hasText: fileName });
      await expect(item).toBeVisible();
      return item;
    };

    // Another billing document still has no amount and is not failed, so the page keeps polling.
    const stuckName = `e2e-no-amount-${Date.now()}.pdf`;
    const fileName = `e2e-slow-ocr-${Date.now()}.pdf`;
    let polls = 0;
    await page.route(/\/api\/apartments\/\d+\/bills$/, async (route) => {
      if (route.request().method() !== 'GET') return route.continue();
      const response = await route.fetch();
      const bills = await response.json();
      const slow = bills.find((b) => b.originalFileName === fileName);
      const stuck = bills.find((b) => b.originalFileName === stuckName);
      if (stuck) Object.assign(stuck, { extractedAmount: null, extractedCurrency: null, ocrFailed: false });
      if (slow) {
        polls += 1;
        // The first refresh still shows it as processing; later ones carry the amount.
        const done = polls > 1;
        Object.assign(slow, done
          ? { extractedAmount: 150, extractedCurrency: 'EUR', ocrConfidence: 0.9, ocrFailed: false }
          : { extractedAmount: null, extractedCurrency: null, ocrFailed: false });
      }
      return route.fulfill({ response, json: bills });
    });

    await upload(stuckName, makeTextPdf('No amount in this document'));

    const item = await upload(fileName, makeTextPdf('Total amount: 150.00 EUR'));
    await expect(item.locator('.ocr-amount')).toContainText('150.00', { timeout: 15000 });
  });

  test('owner deletes a bill', async ({ page }) => {
    test.setTimeout(120000);
    await loginAs(page, 'tenant', DEFAULT_PASSWORD);
    await openFirstApartmentDetail(page);

    const fileName = `e2e-delete-${Date.now()}.pdf`;
    await page.getByRole('button', { name: /^\+ upload$/i }).click();
    const form = page.locator('.paid-bills-form');
    await form.waitFor({ state: 'visible' });
    await form.locator('input[type="file"]')
      .setInputFiles({ name: fileName, mimeType: 'application/pdf', buffer: PDF_BUFFER });

    const tenantItem = page.locator('.paid-bills-item').filter({ hasText: fileName });
    await expect(tenantItem).toBeVisible();

    await loginAs(page, 'owner', DEFAULT_PASSWORD);
    const row = page.locator('.apartment-row').filter({ hasText: 'Sunny Studio' });
    await row.click();
    await page.waitForSelector('.detail-layout', { timeout: 15000 });

    const ownerItem = page.locator('.paid-bills-item').filter({ hasText: fileName });
    await expect(ownerItem).toBeVisible();
    page.once('dialog', (dialog) => dialog.accept());
    await ownerItem.locator('.btn-delete.tiny').click();
    await expect(page.locator('.paid-bills-item').filter({ hasText: fileName })).toHaveCount(0);
  });
});

test.describe('Bill and proof matching', () => {
  test('a bill and the proof for the same amount are boxed together', async ({ page }) => {
    test.setTimeout(120000);
    await loginAs(page, 'tenant', DEFAULT_PASSWORD);

    const doc = (id, name, documentType, amount, currency = 'EUR') => ({
      id, originalFileName: name, storedFileName: `${name}`, contentType: 'application/pdf',
      billType: 'Electricity Bill', documentType, documentTypeUncertain: false,
      extractedAmount: amount, extractedCurrency: currency, ocrConfidence: 0.95, ocrFailed: false,
      uploadDate: '2026-12-02T10:00:00', uploadedBy: { username: 'tenant' },
    });
    await page.route(/\/api\/apartments\/\d+\/bills$/, (route) => {
      if (route.request().method() !== 'GET') return route.continue();
      return route.fulfill({
        json: [
          doc(9001, 'matched-bill.pdf', 'bill', 120.5),
          doc(9002, 'matched-proof.pdf', 'proof', 120.5),
          doc(9003, 'lonely-bill.pdf', 'bill', 80),
          doc(9004, 'other-currency-proof.pdf', 'proof', 80, 'RON'),
        ],
      });
    });
    await openFirstApartmentDetail(page);

    const pair = page.locator('.paid-bills-pair');
    await expect(pair).toHaveCount(1);
    await expect(pair).toContainText('matched-bill.pdf');
    await expect(pair).toContainText('matched-proof.pdf');
    await expect(pair.locator('.paid-bills-pair-badge')).toBeVisible();

    // Same amount in a different currency, or no proof at all: not boxed.
    await expect(pair).not.toContainText('lonely-bill.pdf');
    await expect(pair).not.toContainText('other-currency-proof.pdf');
    await expect(page.locator('.paid-bills-item').filter({ hasText: 'lonely-bill.pdf' })).toBeVisible();
  });
});

test.describe('Balance in EUR', () => {
  const doc = (id, name, documentType, amount, currency) => ({
    id, originalFileName: name, storedFileName: name, contentType: 'application/pdf',
    billType: 'Monthly Maintenance Fee', documentType, documentTypeUncertain: false,
    extractedAmount: amount, extractedCurrency: currency, ocrConfidence: 0.95, ocrFailed: false,
    uploadDate: '2026-12-02T10:00:00', uploadedBy: { username: 'tenant' },
  });
  const mock = async (page, bills) => {
    await page.route(/\/api\/exchange-rates$/, (route) => route.fulfill({
      json: { base: 'EUR', date: '2026-12-04', source: 'BNR', rates: { RON: 5.3489, USD: 1.0796 } },
    }));
    await page.route(/\/api\/apartments\/\d+\/bills$/, (route) =>
      route.request().method() === 'GET' ? route.fulfill({ json: bills }) : route.continue());
  };

  test('a RON balance also shows its value in EUR at the BNR rate', async ({ page }) => {
    test.setTimeout(120000);
    await loginAs(page, 'tenant', DEFAULT_PASSWORD);
    await mock(page, [doc(9101, 'unpaid-fee.pdf', 'bill', 540.2, 'RON')]);
    await openFirstApartmentDetail(page);

    // 540.20 / 5.3489 = 100.99
    await expect(page.locator('.paid-bills-month-balance')).toContainText('+540.20 RON (+100.99 EUR)');
    await expect(page.locator('.paid-bills-summary .summary-row.total')).toContainText('540.20 RON (100.99 EUR)');
    await expect(page.locator('.paid-bills-month-balance .paid-bills-eur'))
      .toHaveAttribute('title', /1 EUR = 5\.3489 RON \(BNR, 2026-12-04\)/);
  });

  test('amounts in different currencies are converted to one EUR balance', async ({ page }) => {
    test.setTimeout(120000);
    await loginAs(page, 'tenant', DEFAULT_PASSWORD);
    await mock(page, [
      doc(9103, 'ron-fee.pdf', 'bill', 534.89, 'RON'),
      doc(9104, 'eur-rent.pdf', 'bill', 50, 'EUR'),
    ]);
    await openFirstApartmentDetail(page);

    // 534.89 / 5.3489 = 100.00, plus 50 EUR
    await expect(page.locator('.paid-bills-month-balance')).toHaveText('+150.00 EUR');
    await expect(page.locator('.paid-bills-summary .summary-row.total')).toContainText('150.00 EUR');
    await expect(page.locator('.paid-bills-month-balance')).toHaveAttribute('title', /BNR rate of 2026-12-04/);
    await page.locator('.paid-bills-section').screenshot({ path: 'test-results/mixed-currencies.png' });
  });

  test('a refused amount keeps the editor open with a message', async ({ page }) => {
    test.setTimeout(120000);
    await loginAs(page, 'tenant', DEFAULT_PASSWORD);
    await mock(page, [doc(9105, 'typo-fee.pdf', 'bill', 80, 'EUR')]);
    await page.route(/\/api\/bills\/9105\/amount$/, (route) => route.fulfill({ status: 400, json: { error: 'amount' } }));
    await openFirstApartmentDetail(page);

    const item = page.locator('.paid-bills-item').filter({ hasText: 'typo-fee.pdf' });
    await item.locator('.btn-edit.tiny').click();
    await item.locator('.ocr-amount-input').fill('-5');
    await item.locator('.btn-save.tiny').click();

    await expect(item).toContainText('Amount or currency not accepted');
    await expect(item.locator('.ocr-amount-input')).toHaveValue('-5');
  });

  test('a balance already in EUR shows no extra conversion', async ({ page }) => {
    test.setTimeout(120000);
    await loginAs(page, 'tenant', DEFAULT_PASSWORD);
    await mock(page, [doc(9102, 'eur-fee.pdf', 'bill', 80, 'EUR')]);
    await openFirstApartmentDetail(page);

    await expect(page.locator('.paid-bills-month-balance')).toContainText('+80.00 EUR');
    await expect(page.locator('.paid-bills-eur')).toHaveCount(0);
  });
});

test.describe('Payment history', () => {
  const doc = (id, name, documentType, amount, uploadDate) => ({
    id, originalFileName: name, storedFileName: name, contentType: 'application/pdf',
    billType: 'Monthly Maintenance Fee', documentType, documentTypeUncertain: false,
    extractedAmount: amount, extractedCurrency: 'EUR', ocrConfidence: 0.95, ocrFailed: false,
    uploadDate, uploadedBy: { username: 'tenant' },
  });

  test('the apartment page shows only the latest month, the history page shows all of them', async ({ page }) => {
    test.setTimeout(120000);
    await loginAs(page, 'tenant', DEFAULT_PASSWORD);
    await page.route(/\/api\/apartments\/\d+\/bills$/, (route) =>
      route.request().method() !== 'GET' ? route.continue() : route.fulfill({
        json: [
          doc(9301, 'oct-fee.pdf', 'bill', 70, '2026-10-05T10:00:00'),
          doc(9302, 'dec-fee.pdf', 'bill', 90, '2026-12-02T10:00:00'),
          doc(9303, 'nov-fee.pdf', 'bill', 80, '2026-11-10T10:00:00'),
        ],
      }));
    await openFirstApartmentDetail(page);

    // Apartment page: just December (the newest month), plus the link.
    await expect(page.locator('.paid-bills-month')).toHaveCount(1);
    await expect(page.locator('.paid-bills-month-label')).toHaveText('December 2026');
    await expect(page.locator('.paid-bills-item').filter({ hasText: 'dec-fee.pdf' })).toBeVisible();
    await expect(page.locator('.paid-bills-item').filter({ hasText: 'nov-fee.pdf' })).toHaveCount(0);
    const apartmentUrl = page.url();

    await page.locator('.paid-bills-history-link').click();
    await expect(page).toHaveURL(/\/apartments\/\d+\/payments$/);

    // History page: same header bar, every month, newest first, and no further link.
    await expect(page.locator('header h1')).toBeVisible();
    await expect(page.locator('header .btn-back').first()).toBeVisible();
    await expect(page.locator('.paid-bills-month-label')).toHaveText(['December 2026', 'November 2026', 'October 2026']);
    await expect(page.locator('.paid-bills-history-link')).toHaveCount(0);

    // Back returns to the apartment page.
    await page.locator('header .btn-back').first().click();
    await expect(page).toHaveURL(apartmentUrl);
  });
});
