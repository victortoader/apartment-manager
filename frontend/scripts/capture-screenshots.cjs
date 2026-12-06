// Captures the README screenshots into docs/screenshots/.
//
//   DEFAULT_PASSWORD=... node scripts/capture-screenshots.cjs      (from frontend/)
//
// Point it at a running app that has the DEMO SEED DATA (app.seed.enabled=true), never at production:
// a screenshot stays in git history. Environment:
//   BASE_URL          app to capture, default http://localhost:3000 (frontend dev server + backend on :8080)
//   DEFAULT_PASSWORD  password of the seeded owner user (required)
//
// Bills and proofs of payment are NOT read from the backend: the list is replaced with the fake documents
// below (and a fixed exchange rate), so the pages show the matching, EUR balances and history without
// calling Bedrock or BNR.

const fs = require('fs');
const path = require('path');
const { chromium } = require('@playwright/test');

const BASE_URL = (process.env.BASE_URL || 'http://localhost:3000').replace(/\/$/, '');
const PASSWORD = process.env.DEFAULT_PASSWORD;
if (!PASSWORD) {
  console.error('DEFAULT_PASSWORD is required (the password of the seeded owner user).');
  process.exit(1);
}
const OUT = path.resolve(__dirname, '..', '..', 'docs', 'screenshots');
const APARTMENT = 'City Loft';

// ---- fake documents: the three latest months, relative to today ----
const pad = (n) => String(n).padStart(2, '0');
function monthsAgo(n, day) {
  const d = new Date();
  d.setDate(1);
  d.setMonth(d.getMonth() - n);
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(day)}T10:00:00`;
}
let nextId = 9000;
const doc = (name, documentType, billType, amount, uploadDate, uploader = 'tenant') => ({
  id: nextId++, originalFileName: name, storedFileName: name, contentType: 'application/pdf',
  billType, documentType, documentTypeUncertain: false,
  extractedAmount: amount, extractedCurrency: 'CHF', ocrConfidence: 0.97, ocrFailed: false,
  uploadDate, uploadedBy: { username: uploader },
});
const MAINT = 'Monthly Maintenance Fee';
const ELEC = 'Electricity Bill';
const NET = 'Internet Subscription';
const OTHER = 'Other Payments';
const BILLS = [
  doc('Nebenkosten_Hausverwaltung.pdf', 'bill', MAINT, 285, monthsAgo(0, 3), 'owner'),
  doc('Zahlung_Nebenkosten_285-00_CHF.pdf', 'proof', MAINT, 285, monthsAgo(0, 5)),
  doc('Stromrechnung_EWZ.pdf', 'bill', ELEC, 126.4, monthsAgo(0, 8), 'owner'),
  doc('Abo_TV_Internet_Swisscom.pdf', 'bill', NET, 69.9, monthsAgo(0, 9), 'owner'),
  doc('Zahlung_Internet_69-90_CHF.pdf', 'proof', NET, 69.9, monthsAgo(0, 10)),
  doc('Nebenkosten_Vormonat.pdf', 'bill', MAINT, 285, monthsAgo(1, 3), 'owner'),
  doc('Zahlung_Nebenkosten_285-00_CHF_Vormonat.pdf', 'proof', MAINT, 285, monthsAgo(1, 6)),
  doc('Stromrechnung_EWZ_Vormonat.pdf', 'bill', ELEC, 118.75, monthsAgo(1, 9), 'owner'),
  doc('Zahlung_Strom_118-75_CHF.pdf', 'proof', ELEC, 118.75, monthsAgo(1, 12)),
  doc('Nebenkosten_vor_2_Monaten.pdf', 'bill', MAINT, 285, monthsAgo(2, 3), 'owner'),
  doc('Zahlung_Nebenkosten_285-00_CHF_2.pdf', 'proof', MAINT, 285, monthsAgo(2, 7)),
  doc('Gasrechnung_Energie_360.pdf', 'bill', OTHER, 96.3, monthsAgo(2, 11), 'owner'),
];
const RATES = {
  base: 'EUR', date: new Date().toISOString().slice(0, 10), source: 'BNR',
  rates: { RON: 5.3489, USD: 1.0796, CHF: 0.9223, GBP: 0.8351 },
};

async function login(page) {
  await page.goto(`${BASE_URL}/login`);
  await page.waitForSelector('.login-form', { timeout: 15000 });
  await page.getByPlaceholder('Username').fill('owner');
  await page.getByPlaceholder('Password').fill(PASSWORD);
  await page.getByRole('button', { name: /sign in/i }).click();
  await page.waitForSelector('.apartment-stack', { timeout: 45000 });
}

// The seed gives every apartment ten gradient placeholders. Replace them with real pictures (scripts/fixtures,
// git-ignored): each apartment gets the same three, in a different order so the main photo differs. Without the
// pictures the placeholders stay.
const APARTMENT_PHOTOS = {
  'Sunny Studio': ['apartment-kitchen.jpg', 'apartment-living-room.jpg', 'apartment-hall.jpg'],
  'Garden Flat': ['apartment-living-room.jpg', 'apartment-hall.jpg', 'apartment-kitchen.jpg'],
  'City Loft': ['apartment-hall.jpg', 'apartment-living-room.jpg', 'apartment-kitchen.jpg'],
};

async function useRealApartmentPhotos(page) {
  const token = await page.evaluate(() => localStorage.getItem('token'));
  const headers = { Authorization: `Bearer ${token}` };
  const apartments = await (await page.request.get(`${BASE_URL}/api/apartments`, { headers })).json();
  for (const apartment of apartments) {
    const files = (APARTMENT_PHOTOS[apartment.title] || []).filter((f) => fs.existsSync(path.join(__dirname, 'fixtures', f)));
    if (!files.length) continue;
    for (const old of apartment.photoPaths || []) {
      await page.request.delete(`${BASE_URL}/api/apartments/${apartment.id}/photos/${old}`, { headers });
    }
    for (const name of files) {
      await page.request.post(`${BASE_URL}/api/apartments/${apartment.id}/photos`, {
        headers,
        multipart: { file: { name, mimeType: 'image/jpeg', buffer: fs.readFileSync(path.join(__dirname, 'fixtures', name)) } },
      });
    }
  }
}

async function openApartment(page) {
  await page.locator('.apartment-row').filter({ hasText: APARTMENT }).first().click();
  await page.waitForSelector('.detail-layout', { timeout: 15000 });
  await page.waitForSelector('.paid-bills-pair', { timeout: 15000 });
}

async function shot(page, name, { fullPage = false } = {}) {
  await page.waitForLoadState('networkidle');
  await page.waitForTimeout(400); // let images and fonts settle
  const file = path.join(OUT, name);
  await page.screenshot({ path: file, type: 'jpeg', quality: 82, fullPage });
  console.log(`${name}  ${(fs.statSync(file).size / 1024).toFixed(0)} KB`);
}

async function elementShot(page, locator, name) {
  await page.waitForLoadState('networkidle');
  const file = path.join(OUT, name);
  await locator.screenshot({ path: file, type: 'jpeg', quality: 82 });
  console.log(`${name}  ${(fs.statSync(file).size / 1024).toFixed(0)} KB`);
}

async function newContext(browser, viewport) {
  const context = await browser.newContext({ viewport, locale: 'en-US' });
  await context.route(/\/api\/exchange-rates$/, (route) => route.fulfill({ json: RATES }));
  // The dashboard card lists the latest bills of each apartment: give the apartment the same fake ones.
  await context.route(/\/api\/apartments\/summary$/, async (route) => {
    const response = await route.fetch();
    const summaries = await response.json();
    const apartment = summaries.find((s) => s.title === APARTMENT);
    if (apartment) {
      apartment.recentBills = BILLS.filter((b) => b.documentType === 'bill').slice(0, 3).map((b) => ({
        id: b.id, originalFileName: b.originalFileName, storedFileName: b.storedFileName,
        billType: b.billType, uploadDate: b.uploadDate,
      }));
    }
    await route.fulfill({ response, json: summaries });
  });
  await context.route(/\/api\/apartments\/\d+\/bills$/, (route) =>
    route.request().method() === 'GET' ? route.fulfill({ json: BILLS }) : route.continue());
  return context;
}

// ---- handover protocol (inspection) with made-up room photos and signatures ----

async function addSection(page, browser, title, rows) {
  await page.getByRole('button', { name: /add section/i }).click();
  const card = page.locator('.insp-card').last();
  await card.locator('.insp-section-title-input').fill(title);
  for (const r of rows) {
    await card.getByRole('button', { name: /add row/i }).click();
    const row = card.locator('.insp-row').last();
    await row.locator('input').first().fill(r.detail);
    await row.locator('textarea').fill(r.text);
    await row.locator('select').selectOption(r.status);
    if (r.cost) await row.getByPlaceholder('Cost share').fill(r.cost);
    // photoFile: a photo from scripts/fixtures. Those pictures are git-ignored (see the README), so on a clone
    // without them the row simply has no photo.
    const photo = r.photoFile && path.join(__dirname, 'fixtures', r.photoFile);
    if (photo && fs.existsSync(photo)) {
      await row.locator('input[type="file"]').last()
        .setInputFiles({ name: r.photoFile, mimeType: 'image/jpeg', buffer: fs.readFileSync(photo) });
      await row.locator('.insp-photo-chip').first().waitFor({ timeout: 30000 });
    }
  }
}

// Puts a signature picture (scripts/fixtures) on a signature pad. The picture is drawn onto the pad's canvas, then a
// click makes the pad report its canvas, the same way it does after someone signs with the mouse or a finger.
async function signWithImage(page, pad, fixture) {
  const file = path.join(__dirname, 'fixtures', fixture);
  if (!fs.existsSync(file)) { // the signature pictures are git-ignored (see the README): fall back to a scribble
    await pad.scrollIntoViewIfNeeded();
    const b = await pad.boundingBox();
    await page.mouse.move(b.x + 30, b.y + b.height / 2);
    await page.mouse.down();
    for (let i = 0; i <= 40; i++) await page.mouse.move(b.x + 30 + i * 6, b.y + b.height / 2 + Math.sin(i / 3) * 25);
    await page.mouse.up();
    return;
  }
  const src = `data:image/png;base64,${fs.readFileSync(file).toString('base64')}`;
  await pad.scrollIntoViewIfNeeded();
  await pad.evaluate(async (canvas, dataUrl) => {
    const img = new Image();
    img.src = dataUrl;
    await img.decode();
    const ratio = window.devicePixelRatio || 1;
    const w = canvas.width / ratio;
    const h = canvas.height / ratio;
    const scale = Math.min(w / img.width, h / img.height) * 0.92; // keep the proportions, leave a margin
    const dw = img.width * scale;
    const dh = img.height * scale;
    canvas.getContext('2d').drawImage(img, (w - dw) / 2, (h - dh) / 2, dw, dh);
  }, src);
  const box = await pad.boundingBox();
  await page.mouse.click(box.x + 4, box.y + 4);
}

async function captureInspection(page, browser, apartmentId) {
  page.on('dialog', (dialog) => dialog.accept());
  await page.goto(`${BASE_URL}/apartments/${apartmentId}/inspections/new`);
  await page.waitForSelector('.inspection-form', { timeout: 15000 });
  await page.waitForTimeout(1500); // the property and address are filled in from the apartment

  const fill = async (headingPattern, values) => {
    const section = page.locator('.insp-section').filter({ has: page.getByRole('heading', { name: headingPattern }) });
    for (const [label, value] of Object.entries(values)) await section.getByLabel(label, { exact: true }).fill(value);
  };
  await fill(/moving out tenant/i, {
    'First Name': 'Lukas', Name: 'Meier', Address: 'Limmatstrasse 210', 'Postal Code': '8005',
    City: 'Zürich', Phone: '+41 44 555 01 23', Email: 'lukas.meier@example.com',
  });
  await fill(/moving in tenant/i, {
    'First Name': 'Elena', Name: 'Keller', Address: 'Seestrasse 36', 'Postal Code': '8002',
    City: 'Zürich', Phone: '+41 79 555 04 56', Email: 'elena.keller@example.com',
  });
  await page.getByLabel('Object Number').fill('LOFT-2B');
  await page.getByLabel('Incoming Party').fill('Elena Keller');

  await addSection(page, browser, 'Living room', [
    { detail: 'Floor', text: 'Oak parquet, light scratches near the entrance', status: 'defect', cost: '50%' },
    { detail: 'Dining table', text: 'Surface scratched, water stains near the centre seam', status: 'defect', cost: '30%', photoFile: 'dining-table-scratches.jpg' },
    { detail: 'Walls', text: 'Freshly painted, no marks', status: 'new' },
    { detail: 'Window', text: 'Double glazed, opens and closes properly', status: 'normal' },
  ]);
  await addSection(page, browser, 'Bathroom', [
    { detail: 'Tiles and mirror', text: 'Clean, no cracks', status: 'normal' },
    { detail: 'Tap', text: 'Dripping when closed, needs a new seal', status: 'defect', cost: '100%' },
  ]);
  await addSection(page, browser, 'Kitchen', [
    { detail: 'Oven and hob', text: 'Working, cleaned before handover', status: 'normal' },
    { detail: 'Refrigerator inner door', text: 'Inner door panel cracked, insulation foam exposed', status: 'defect', cost: '100%', photoFile: 'fridge-inner-door-cracked.jpg' },
    { detail: 'Refrigerator', text: 'Stainless steel door scratched, visible on the lower half', status: 'defect', cost: '40%', photoFile: 'fridge-door-scratches.jpg' },
    { detail: 'Dishwasher', text: 'Not installed', status: 'missing' },
  ]);

  await page.locator('.insp-conf-textarea').fill(
    'The apartment was inspected together and documented.\nDefects found later must be reported in writing within 7 days.');

  const rows = page.locator('.insp-signature-row');
  const people = [
    ['Elena Keller', 'Zürich', 'signature-1.png'],
    ['Thomas Brunner', 'Zürich', 'signature-2.png'],
  ];
  for (let i = 0; i < people.length; i++) {
    await rows.nth(i).getByPlaceholder('Name').fill(people[i][0]);
    await rows.nth(i).getByPlaceholder('City').fill(people[i][1]);
    await signWithImage(page, rows.nth(i).locator('.signature-pad'), people[i][2]);
  }

  await page.getByRole('button', { name: /^save$/i }).click();
  await page.waitForTimeout(1500);
  await page.getByRole('button', { name: /generate pdf/i }).click();
  const downloadButton = page.getByRole('button', { name: /download pdf/i });
  await downloadButton.waitFor({ state: 'visible', timeout: 60000 });

  const [download] = await Promise.all([page.waitForEvent('download', { timeout: 30000 }), downloadButton.click()]);
  const pdf = path.join(OUT, 'handover-protocol.pdf');
  await download.saveAs(pdf);
  console.log(`handover-protocol.pdf  ${(fs.statSync(pdf).size / 1024).toFixed(0)} KB` +
    '  (pages 1-2 for the README: pdftoppm -jpeg -r 90 -f 1 -l 2 handover-protocol.pdf 08-protocol-page)');

  // The whole form is 3600 px tall, so only the sections are shown. The signature pads are deliberately not
  // captured: the signatures should be visible only inside the generated PDF.
  await elementShot(page, page.locator('.insp-section').filter({ has: page.getByRole('heading', { name: /inspection sections/i }) }),
    '06-inspection-sections.jpg');
}

(async () => {
  fs.mkdirSync(OUT, { recursive: true });
  const browser = await chromium.launch();
  try {
    // Desktop
    const desktop = await newContext(browser, { width: 1400, height: 900 });
    const page = await desktop.newPage();
    await login(page);
    await useRealApartmentPhotos(page);
    await page.reload();
    await page.waitForSelector('.apartment-stack');
    await page.setViewportSize({ width: 1400, height: 620 }); // the dashboard is short
    await shot(page, '01-dashboard.jpg');
    await page.setViewportSize({ width: 1400, height: 900 });

    await openApartment(page);
    const apartmentId = page.url().match(/\/apartments\/(\d+)/)[1];
    await shot(page, '02-apartment.jpg', { fullPage: true });

    await page.locator('.paid-bills-history-link').click();
    await page.waitForURL(/\/payments$/);
    await page.waitForSelector('.paid-bills-month');
    await shot(page, '03-payment-history.jpg', { fullPage: true });

    await page.goto(`${BASE_URL}/presentations/apartments/${apartmentId}`);
    await page.waitForSelector('.pres-container, .pres-page, img', { timeout: 15000 });
    await shot(page, '04-presentation.jpg');

    await captureInspection(page, browser, apartmentId);
    await desktop.close();

    // Phone
    const phone = await newContext(browser, { width: 390, height: 844 });
    const mobile = await phone.newPage();
    await login(mobile);
    await openApartment(mobile);
    await shot(mobile, '05-mobile-apartment.jpg', { fullPage: true });
    await phone.close();
  } finally {
    await browser.close();
  }
})().catch((err) => {
  console.error(err);
  process.exit(1);
});
