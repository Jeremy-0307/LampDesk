const fs = require('node:fs')
fs.mkdirSync('build', { recursive: true })
const { chromium } = require('playwright'),
  assert = require('node:assert/strict')
;(async () => {
  const browser = await chromium.launch({ channel: 'chrome', headless: true })
  try {
    const page = await browser.newPage({ isMobile: true, hasTouch: true, deviceScaleFactor: 2 })
    const errors = []
    page.on('pageerror', (e) => errors.push(e.message))
    await page.addInitScript(() => {
      window.sent = []
      window.Lamp = { press: (k) => sent.push(k) }
    })
    for (const [width, height] of [
      [360, 640],
      [320, 610],
      [412, 860],
      [360, 740],
      [390, 778],
    ]) {
      await page.setViewportSize({ width, height })
      await page.goto('file://' + process.cwd() + '/assets/remote.html')
      await page.evaluate(() =>
        window.sync({
          enabled: true,
          canCheck: true,
          permission: true,
          paired: false,
          link: 'Connect Mac',
          status: '',
          mode: 'Extended',
          compare: true,
          active: false,
          pairing: false,
          details: '2M · 1650 B',
          command: '',
        })
      )
      const sizes = await page.evaluate(() => [
        document.documentElement.scrollWidth,
        document.documentElement.scrollHeight,
        document.querySelector('.bank:last-child').clientHeight,
      ])
      console.log(width, height, sizes)
      assert(sizes[0] <= width)
      if (width >= 360) assert(sizes[1] <= height)
      if (width === 390 || (width === 360 && height === 640))
        await page.screenshot({ path: 'build/preview-' + width + '.png' })
      assert.equal(await page.locator('h1').count(), 0)
      assert.equal(await page.locator('.case button:visible').count(), 5)
      await page.locator('#gear').tap()
      for (const k of ['connect', 'T', 'B-', 'B+', 'C-', 'C+'])
        await page.locator('[data-key="' + k + '"]').tap()
      await page.locator('#gear').tap()
      assert(await page.locator('dialog').isVisible())
      assert.equal(await page.locator('#check').textContent(), 'Compare speeds · 10 changes')
      assert.equal(await page.locator('#speed').textContent(), 'Extended')
      await page.locator('#check').tap()
      await page.evaluate(() =>
        window.sync({
          testing: true,
          enabled: false,
          permission: true,
          link: 'Connect Mac',
          status: '',
          mode: 'Extended',
          compare: true,
          active: true,
          pairing: false,
          details: 'Ready',
          command: 'DIMMER',
          result: 'Trial 1 of 10',
        })
      )
      assert(await page.locator('#power').isDisabled())
      assert.equal(await page.locator('#check').textContent(), 'Stop test')
      await page.locator('#check').tap()
      await page.evaluate(() =>
        window.sync({
          testing: false,
          canCheck: true,
          enabled: true,
          permission: true,
          link: 'Connect Mac',
          status: '',
          mode: 'Extended',
          compare: true,
          active: false,
          pairing: false,
          details: '2M',
          command: '',
        })
      )
      await page.locator('[data-key=speed]').tap()
      await page.locator('[data-key=pair]').tap()
      assert.deepEqual(await page.evaluate(() => sent), [
        'connect',
        'T',
        'B-',
        'B+',
        'C-',
        'C+',
        'check',
        'stopCheck',
        'speed',
        'pair',
      ])
    }
    const dial = page.locator('#power')
    const { x, y, width, height } = await dial.boundingBox()
    const cx = x + width / 2,
      cy = y + height / 2
    const point = (deg) => [
      cx + width * 0.37 * Math.sin((deg * Math.PI) / 180),
      cy - height * 0.37 * Math.cos((deg * Math.PI) / 180),
    ]
    await page.evaluate(() => (sent.length = 0))
    const drag = async (degrees, hold = false, start = 0) => {
      await page.mouse.move(...point(start))
      await page.mouse.down()
      if (hold) await page.waitForTimeout(350)
      await page.mouse.move(...point(start + degrees), { steps: 5 })
      await page.mouse.up()
    }
    await drag(23)
    await drag(-23, false, 280)
    await drag(23, true)
    await drag(-23, true)
    await drag(2, true)
    await drag(-14)
    assert.deepEqual(await page.evaluate(() => sent), ['B+', 'B-', 'C+', 'C-'])
    const cdp = await page.context().newCDPSession(page)
    async function finger(type, deg) {
      const [x, y] = point(deg)
      await cdp.send('Input.dispatchTouchEvent', {
        type,
        touchPoints: deg === undefined ? [] : [{ x, y, id: 1 }],
      })
    }
    await finger('touchStart', 0)
    await finger('touchMove', 12)
    await finger('touchMove', 27)
    await finger('touchEnd')
    await finger('touchStart', 0)
    await finger('touchCancel')
    await dial.press('Enter')
    await page.locator('[data-key="B-"]').press('Space')
    assert.deepEqual(await page.evaluate(() => sent), ['B+', 'B-', 'C+', 'C-', 'B+', 'T', 'B-'])
    assert.deepEqual(errors, [])
    console.log('Touch, drag, hold, cancel and keyboard checks passed.')
  } finally {
    await browser.close()
  }
})().catch((e) => {
  console.error(e)
  process.exitCode = 1
})
