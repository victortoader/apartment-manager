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
  extractedAmount: amount, extractedCurrency: 'RON', ocrConfidence: 0.97, ocrFailed: false,
  uploadDate, uploadedBy: { username: uploader },
});
const MAINT = 'Monthly Maintenance Fee';
const ELEC = 'Electricity Bill';
const NET = 'Internet Subscription';
const OTHER = 'Other Payments';
const BILLS = [
  doc('Intretinere_asociatie.pdf', 'bill', MAINT, 540.2, monthsAgo(0, 3), 'owner'),
  doc('Transfer_540-20_RON.pdf', 'proof', MAINT, 540.2, monthsAgo(0, 5)),
  doc('Factura_electrica.pdf', 'bill', ELEC, 212.75, monthsAgo(0, 8), 'owner'),
  doc('Abonament_TV_Internet.pdf', 'bill', NET, 69.99, monthsAgo(0, 9), 'owner'),
  doc('Transfer_69-99_RON.pdf', 'proof', NET, 69.99, monthsAgo(0, 10)),
  doc('Intretinere_luna_trecuta.pdf', 'bill', MAINT, 515, monthsAgo(1, 3), 'owner'),
  doc('Transfer_515_RON.pdf', 'proof', MAINT, 515, monthsAgo(1, 6)),
  doc('Factura_electrica_luna_trecuta.pdf', 'bill', ELEC, 198.4, monthsAgo(1, 9), 'owner'),
  doc('Transfer_198-40_RON.pdf', 'proof', ELEC, 198.4, monthsAgo(1, 12)),
  doc('Intretinere_acum_2_luni.pdf', 'bill', MAINT, 515, monthsAgo(2, 3), 'owner'),
  doc('Transfer_515_RON_2.pdf', 'proof', MAINT, 515, monthsAgo(2, 7)),
  doc('Factura_gaz.pdf', 'bill', OTHER, 143.1, monthsAgo(2, 11), 'owner'),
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

// Runs in the browser: draws a simple illustrated "photo" of a room and returns it as a JPEG data URL.
function drawRoom(kind) {
  const canvas = document.createElement('canvas');
  canvas.width = 800;
  canvas.height = 600;
  const g = canvas.getContext('2d');
  const rect = (x, y, w, h, color) => { g.fillStyle = color; g.fillRect(x, y, w, h); };
  const line = (x1, y1, x2, y2, color, width = 1) => {
    g.strokeStyle = color; g.lineWidth = width; g.beginPath(); g.moveTo(x1, y1); g.lineTo(x2, y2); g.stroke();
  };

  if (kind === 'living') {
    rect(0, 0, 800, 600, '#e9e1d2');
    rect(0, 390, 800, 210, '#b98a5b');
    for (let x = 0; x < 800; x += 70) line(x, 390, x - 40, 600, '#9a7248', 2);
    for (let y = 430; y < 600; y += 45) line(0, y, 800, y, '#a77c50', 1);
    rect(520, 60, 210, 230, '#ffffff');
    rect(532, 72, 186, 206, '#a9d3ee');
    line(625, 72, 625, 278, '#ffffff', 6);
    line(532, 175, 718, 175, '#ffffff', 6);
    rect(70, 300, 330, 120, '#59616b');
    rect(70, 260, 330, 60, '#6a727d');
    for (let i = 0; i < 6; i++) line(430 + i * 25, 470 + i * 8, 520 + i * 25, 455 + i * 8, '#d9b48a', 3); // scratches
  } else if (kind === 'bathroom') {
    rect(0, 0, 800, 600, '#f4f6f7');
    for (let x = 0; x < 800; x += 60) line(x, 0, x, 600, '#d3dade', 2);
    for (let y = 0; y < 600; y += 60) line(0, y, 800, y, '#d3dade', 2);
    rect(260, 80, 280, 200, '#cfe3ef');
    rect(250, 70, 300, 10, '#8c98a1'); rect(250, 280, 300, 10, '#8c98a1');
    rect(220, 340, 360, 70, '#ffffff');
    rect(250, 410, 300, 190, '#e6eaed');
    rect(380, 300, 40, 40, '#aeb8bf');
  } else if (kind === 'kitchen') {
    rect(0, 0, 800, 600, '#eef0f2');
    rect(0, 380, 800, 220, '#c9ced3');
    rect(40, 90, 720, 130, '#8a5a3c');
    for (let x = 40; x < 760; x += 120) { line(x, 90, x, 220, '#6e4630', 3); rect(x + 50, 150, 20, 8, '#d8c9a0'); }
    rect(40, 300, 720, 30, '#d9d9d9');
    rect(80, 330, 260, 270, '#2c2f33');
    rect(100, 370, 220, 150, '#16181a');
    rect(110, 345, 20, 12, '#cfcfcf'); rect(150, 345, 20, 12, '#cfcfcf'); rect(190, 345, 20, 12, '#cfcfcf');
    rect(450, 300, 200, 30, '#bfc6cc');
  } else {
    rect(0, 0, 800, 600, '#dfe6ea');
    rect(120, 400, 560, 200, '#f8f9fa');
    g.fillStyle = '#e1e6e9'; g.beginPath(); g.ellipse(400, 470, 250, 60, 0, 0, Math.PI * 2); g.fill();
    rect(380, 120, 40, 200, '#aab3ba');
    g.strokeStyle = '#aab3ba'; g.lineWidth = 28; g.beginPath(); g.moveTo(400, 130); g.quadraticCurveTo(400, 70, 520, 90); g.stroke();
    g.fillStyle = '#4a9bd6';
    [[520, 200], [521, 250], [519, 300], [520, 350]].forEach(([x, y]) => { g.beginPath(); g.ellipse(x, y, 8, 12, 0, 0, Math.PI * 2); g.fill(); });
  }

  g.fillStyle = 'rgba(0,0,0,0.45)';
  g.fillRect(560, 556, 232, 36);
  g.fillStyle = '#ffffff';
  g.font = 'bold 18px sans-serif';
  g.fillText('DEMO PHOTO', 612, 580);
  return canvas.toDataURL('image/jpeg', 0.85);
}

async function makePhoto(browser, kind) {
  const page = await browser.newPage();
  const dataUrl = await page.evaluate(drawRoom, kind);
  await page.close();
  return Buffer.from(dataUrl.split(',')[1], 'base64');
}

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
    if (r.photo || r.photoFile) {
      // photoFile: a real photo from scripts/fixtures; photo: a drawn "DEMO PHOTO" of that kind of room
      const buffer = r.photoFile ? fs.readFileSync(path.join(__dirname, 'fixtures', r.photoFile)) : await makePhoto(browser, r.photo);
      const name = r.photoFile || `${r.photo}-${r.detail.toLowerCase().replace(/\W+/g, '-')}.jpg`;
      await row.locator('input[type="file"]').last().setInputFiles({ name, mimeType: 'image/jpeg', buffer });
      await row.locator('.insp-photo-chip').first().waitFor({ timeout: 30000 });
    }
  }
}

// Puts a signature picture (scripts/fixtures) on a signature pad. The picture is drawn onto the pad's canvas, then a
// click makes the pad report its canvas, the same way it does after someone signs with the mouse or a finger.
async function signWithImage(page, pad, fixture) {
  const src = `data:image/png;base64,${fs.readFileSync(path.join(__dirname, 'fixtures', fixture)).toString('base64')}`;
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
    'First Name': 'Daniel', Name: 'Weber', Address: 'Industrial Way 789', 'Postal Code': '10243',
    City: 'Berlin', Phone: '+49 30 5550 1234', Email: 'daniel.weber@example.com',
  });
  await fill(/moving in tenant/i, {
    'First Name': 'Mara', Name: 'Ionescu', Address: 'Industrial Way 789', 'Postal Code': '10243',
    City: 'Berlin', Phone: '+49 30 5550 9876', Email: 'mara.ionescu@example.com',
  });
  await page.getByLabel('Object Number').fill('LOFT-2B');
  await page.getByLabel('Incoming Party').fill('Mara Ionescu');

  await addSection(page, browser, 'Living room', [
    { detail: 'Floor', text: 'Oak laminate, light scratches near the entrance', status: 'defect', cost: '50%', photo: 'living' },
    { detail: 'Dining table', text: 'Surface scratched, water stains near the centre seam', status: 'defect', cost: '30%', photoFile: 'dining-table-scratches.jpg' },
    { detail: 'Walls', text: 'Freshly painted, no marks', status: 'new' },
    { detail: 'Window', text: 'Double glazed, opens and closes properly', status: 'normal' },
  ]);
  await addSection(page, browser, 'Bathroom', [
    { detail: 'Tiles and mirror', text: 'Clean, no cracks', status: 'normal', photo: 'bathroom' },
    { detail: 'Tap', text: 'Dripping when closed, needs a new seal', status: 'defect', cost: '100%', photo: 'tap' },
  ]);
  await addSection(page, browser, 'Kitchen', [
    { detail: 'Oven and hob', text: 'Working, cleaned before handover', status: 'normal', photo: 'kitchen' },
    { detail: 'Refrigerator', text: 'Stainless steel door scratched, visible on the lower half', status: 'defect', cost: '40%', photoFile: 'fridge-door-scratches.jpg' },
    { detail: 'Dishwasher', text: 'Not installed', status: 'missing' },
  ]);

  await page.locator('.insp-conf-textarea').fill(
    'The apartment was inspected together and documented.\nDefects found later must be reported in writing within 7 days.');

  const rows = page.locator('.insp-signature-row');
  const people = [
    ['Mara Ionescu', 'Berlin', 'signature-1.png'],
    ['Andrei Popescu', 'Berlin', 'signature-2.png'],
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
    '  (render its pages for the README with e.g.: pdftoppm -jpeg -r 70 handover-protocol.pdf 08-protocol-page)');

  // The whole form is 3600 px tall; two focused pictures read better than one long one.
  await elementShot(page, page.locator('.insp-section').filter({ has: page.getByRole('heading', { name: /inspection sections/i }) }),
    '06-inspection-sections.jpg');
  await elementShot(page, page.locator('.insp-section').filter({ has: page.getByRole('heading', { name: /^signatures$/i }) }),
    '07-inspection-signatures.jpg');
}

(async () => {
  fs.mkdirSync(OUT, { recursive: true });
  const browser = await chromium.launch();
  try {
    // Desktop
    const desktop = await newContext(browser, { width: 1400, height: 900 });
    const page = await desktop.newPage();
    await login(page);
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
