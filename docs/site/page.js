import { scenes, mount, sheet } from './scenes.js'
import { getStroke } from './lib/freehand.js'

const { gsap, ScrollTrigger, Draggable } = window
gsap.registerPlugin(ScrollTrigger, Draggable, window.InertiaPlugin, window.DrawSVGPlugin)
const $ = (s, from = document) => from.querySelector(s)
const $$ = (s, from = document) => [...from.querySelectorAll(s)]
const calm = matchMedia('(prefers-reduced-motion: reduce)').matches
const upright = matchMedia('(max-width: 560px)')
document.documentElement.classList.toggle('still', calm)
const press = (buttons, chosen) => buttons.forEach((b) => b.setAttribute('aria-pressed', b === chosen))

/* ---------- Ink ---------- */
const PENS = { blue: { size: 6, fill: 'var(--blue)' }, red: { size: 6, fill: '#de3426' }, marker: { size: 24, fill: '#ffd23f', thin: 0, blend: true }, paper: { size: 9, fill: '#1f3fa8' } }

/** Draws one line, from the pointer that went down until it goes up. `place` turns an event into a point of the svg. */
function write(svg, event, pen, place) {
  const path = document.createElementNS('http://www.w3.org/2000/svg', 'path')
  path.setAttribute('style', `fill:${pen.fill}${pen.blend ? ';opacity:.55' : ''}`)
  svg.append(path)
  const pad = event.currentTarget
  const points = []
  const add = (e) => {
    for (const one of e.getCoalescedEvents?.().length ? e.getCoalescedEvents() : [e]) points.push([...place(one), one.pressure || 0.5])
    const edge = getStroke(points, { size: pen.size, thinning: pen.thin ?? 0.55, smoothing: 0.6, streamline: 0.45, simulatePressure: event.pointerType !== 'pen' })
    path.setAttribute('d', edge.reduce((d, [x, y], i) => {
      const [nx, ny] = edge[(i + 1) % edge.length]
      return `${d}${x.toFixed(1)} ${y.toFixed(1)} ${((x + nx) / 2).toFixed(1)} ${((y + ny) / 2).toFixed(1)} `
    }, `M${edge[0][0].toFixed(1)} ${edge[0][1].toFixed(1)}Q`) + 'Z')
  }
  const move = (e) => e.pointerId === event.pointerId && add(e)
  const end = (e) => {
    if (e.pointerId !== event.pointerId) return
    for (const [name, f] of [['pointermove', move], ['pointerup', end], ['pointercancel', end]]) pad.removeEventListener(name, f)
  }
  try { pad.setPointerCapture(event.pointerId) } catch {}
  pad.addEventListener('pointermove', move)
  pad.addEventListener('pointerup', end)
  pad.addEventListener('pointercancel', end)
  add(event)
  return path
}

/* ---------- The top: watch, tap, write ---------- */
{
  const demo = $('#demo'), screen = $('#screen'), video = $('#video'), edge = $('#edge'), done = $('#done'), play = $('#play'), hint = $('#hint'), own = $('#own')
  const picks = $$('.subjects button')
  const order = picks.map((b) => b.dataset.scene)
  let film, scene, at = -1, isPage = false, isSeen = true, wants = !calm, tour = !calm, motion
  let next

  const later = (seconds, f) => { next?.kill(); if (tour) next = gsap.delayedCall(seconds, f) }
  const run = () => {
    film.paused(!(wants && isSeen && !isPage))
    play.classList.toggle('rests', !wants)
    play.setAttribute('aria-label', wants ? 'Pause the video' : 'Play the video')
  }
  const say = (text) => { hint.textContent = text }

  function load(id) {
    film?.kill()
    scene = scenes[id]
    at = order.indexOf(id)
    film = mount($('#picture'), scene)
    film.eventCallback('onUpdate', ((old) => function () { old?.call(this); $('#progress').style.transform = `scaleX(${0.2 + 0.6 * film.progress()})` })(film.eventCallback('onUpdate')))
    film.progress(calm ? scene.still : scene.from)
    $('#heading').textContent = scene.heading
    $('#book').textContent = scene.book
    $('#length').textContent = scene.minutes
    const line = (text, i, left, top, kind = '') => `<i class="${kind}" style="--n:${i};--x:${left}%;--y:${top}%">${text}</i>`
    $('#notes').innerHTML = scene.side.map((t, i) => line(t, i, 67.5, 20.5 + i * 6, i ? '' : 'red')).join('')
      + scene.below.map((t, i) => line(t, i + 3, 3.6, 80.5 + i * 6, i === scene.mark ? 'mark' : '')).join('')
    const marks = $('#marks g')
    marks.innerHTML = scene.marks
    marks.style.stroke = scene.marksInk
    press(picks, picks[at])
  }

  /** The video lies on the page, or fills the screen. */
  const lying = () => (upright.matches ? { xPercent: 3.4, y: () => screen.clientWidth * 0.153, scale: 0.932 } : { xPercent: 3.4, y: () => screen.clientHeight * 0.164, scale: 0.615 })
  const filling = () => ({ xPercent: 0, y: () => (screen.clientHeight - video.clientHeight) / 2, scale: 1 })

  function turn(toPage, byHand) {
    isPage = toPage
    demo.classList.toggle('is-page', toPage)
    demo.classList.remove('writes')
    edge.inert = toPage
    done.inert = !toPage
    play.inert = toPage
    own.innerHTML = ''
    run()
    motion?.kill()
    const notes = $$('#notes i'), marks = $$('#marks path'), quick = calm ? 0 : 1
    motion = gsap.timeline()
    if (toPage) {
      // The notes are about something that has to be in the picture.
      if (film.progress() < scene.good[0] || film.progress() > scene.good[1]) film.progress(scene.still)
      motion.set('.page', { visibility: 'visible' }).set(notes, { clipPath: 'inset(-20% 100% -20% 0%)' }).set(marks, { drawSVG: '0%' })
        .fromTo('#blink', { opacity: calm ? 0 : 0.85 }, { opacity: 0, duration: 0.35 * quick, ease: 'power2.out' }, 0)
        .to(video, { ...lying(), duration: 0.62 * quick, ease: 'power3.inOut' }, 0.05 * quick)
        .to(edge, { xPercent: 100, duration: 0.25 * quick, ease: 'power2.in' }, 0)
        .to(marks, { drawSVG: '100%', duration: 0.55 * quick, stagger: 0.35 * quick, ease: 'power1.inOut' }, 0.8 * quick)
      notes.forEach((n, i) => motion.to(n, { clipPath: 'inset(-20% -2% -20% 0%)', duration: Math.max(0.35, n.textContent.length * 0.024) * quick, ease: 'none' }, i ? '>0.1' : 1.5 * quick))
      const touch = matchMedia('(pointer: coarse)').matches
      motion.add(() => { if (isPage) say(touch ? 'Now you. Tap the page, then write with your finger.' : 'Now you. Write on the page, it works.') })
      say('The video waits.')
    } else {
      motion.set(marks, { drawSVG: '0%' }, 0)
        .to(video, { ...filling(), duration: 0.5 * quick, ease: 'power3.inOut' }, 0)
        .to(edge, { xPercent: 0, duration: 0.3 * quick, ease: 'power3.out' }, 0.35 * quick)
        .set('.page', { visibility: 'hidden' })
      say('Something matters? Tap the red tab.')
    }
    if (byHand) (toPage ? done : edge).focus({ preventScroll: true })
  }

  // Goes once through all subjects for everybody who only looks, and stops as soon as somebody touches it.
  function show(i) {
    load(order[i])
    turn(false)
    later(3.4, () => { turn(true); if (i + 1 < order.length) later(5.6, () => show(i + 1)) })
  }
  const mine = () => { tour = false; next?.kill() }

  edge.addEventListener('click', () => { mine(); turn(true, true) })
  done.addEventListener('click', () => { mine(); wants = !calm; turn(false, true) })
  play.addEventListener('click', () => { mine(); wants = !wants; run() })
  picks.forEach((b) => b.addEventListener('click', () => { mine(); wants = !calm; load(b.dataset.scene); turn(false) }))
  own.addEventListener('pointerdown', (e) => {
    mine()
    if (e.pointerType === 'touch' && !demo.classList.contains('writes')) return
    e.preventDefault()
    const box = own.getBoundingClientRect(), k = 1600 / box.width
    own.setAttribute('viewBox', `0 0 1600 ${box.height * k}`)
    write(own, e, { ...PENS.paper, size: upright.matches ? 20 : 11 }, (p) => [(p.clientX - box.left) * k, (p.clientY - box.top) * k])
  })
  // A finger scrolls the page first; a tap on the sheet lets it write.
  own.addEventListener('click', () => { if (!demo.classList.contains('writes')) { demo.classList.add('writes'); if (matchMedia('(pointer: coarse)').matches) say('Write! Tap Done when you are ready.') } })

  load(order[0])
  gsap.set(video, filling())
  if (calm) turn(false)
  else show(0)
  new IntersectionObserver(([e]) => { isSeen = e.isIntersecting; run(); next?.paused(!isSeen) }).observe(demo)
  addEventListener('resize', () => { if (!motion?.isActive()) gsap.set(video, isPage ? lying() : filling()) })
}

/* ---------- The desk ---------- */
{
  const wide = [[4, 45, -5], [45, 7, 4], [69, 28, -4], [25, 58, 3], [72, 63, 5], [48, 45, -6]]
  const tall = [[-8, 34, -5], [47, 30, 4], [-4, 51, 4], [46, 49, -5], [2, 69, -3], [48, 68, 5]]
  const list = Object.values(scenes)
  const small = innerWidth <= 860
  const books = (count) => list.map((s) => `<div style="--c:${s.cover}">${count ? `<b>${s.book}</b><small>${count[s.book]}</small>` : ''}</div>`).join('')
  $('.backs').innerHTML = books()
  $('.fronts').innerHTML = books({ Kitchen: '4 lessons', Calculus: '9 lessons', Drawing: '3 lessons', Python: '6 lessons', Piano: '7 lessons', Geography: '2 lessons' })
  $('.pages').innerHTML = list.map((_, i) => { const [x, y, r] = (small ? tall : wide)[i]; return `<div class="p" style="--x:${x}%;--y:${y}%;--r:${r}deg"><div></div></div>` }).join('')
  const pages = $$('.p'), sheets = pages.map((p) => p.firstChild), backs = $$('.backs div'), fronts = $$('.fronts div')
  sheets.forEach((el, i) => sheet(el, list[i]))

  if (!calm) {
    let drags = []
    if (matchMedia('(pointer: fine)').matches) drags = Draggable.create(sheets, { type: 'x,y', inertia: true, bounds: '#desk', edgeResistance: 0.7, zIndexBoost: false, cursor: 'grab', activeCursor: 'grabbing', onPress() { gsap.set(this.target.parentNode, { zIndex: ++top }) } })
    let top = 6, isTidy = false
    const tidy = (yes) => {
      if (yes === isTidy) return
      isTidy = yes
      drags.forEach((d) => d.enabled(!yes))
      if (yes) gsap.to(sheets, { x: 0, y: 0, duration: 0.4, ease: 'power3.out', overwrite: true })
    }
    const middle = (el) => { let x = el.offsetWidth / 2, y = el.offsetHeight / 2; for (let e = el; e && e.id !== 'desk'; e = e.offsetParent) { x += e.offsetLeft; y += e.offsetTop } return [x, y] }
    gsap.set(fronts, { transformPerspective: 1100 })
    const tl = gsap.timeline({ defaults: { ease: 'power2.inOut' }, scrollTrigger: { trigger: '#desk', start: 'top top', end: '+=190%', pin: true, scrub: 0.5, invalidateOnRefresh: true, onUpdate: (s) => tidy(s.progress > 0.1) } })
    tl.to('.t1', { autoAlpha: 0, y: -30, duration: 0.12 }, 0.16)
      .fromTo('.t2', { autoAlpha: 0, y: 40 }, { autoAlpha: 1, y: 0, duration: 0.14 }, 0.27)
      .set('.shelf', { visibility: 'visible' }, 0.14)
      .fromTo([backs, fronts], { y: () => innerHeight * 0.75 }, { y: 0, duration: 0.26, stagger: { each: 0.02, from: 'start' }, ease: 'power3.out' }, 0.14)
    pages.forEach((p, i) => {
      const start = 0.3 + i * 0.075
      tl.to(p, {
        x: () => middle(backs[i])[0] - middle(p)[0], y: () => middle(backs[i])[1] - middle(p)[1],
        scale: () => (backs[i].offsetWidth * 0.9) / p.offsetWidth, duration: 0.2,
      }, start)
        .to(sheets[i], { rotation: () => -wide[i][2] * (small ? 0 : 1) - (small ? tall[i][2] : 0), duration: 0.2 }, start)
        // Never quite open: behind a cover, its title would be the wrong way round.
        .to(fronts[i], { rotationY: -82, duration: 0.1, ease: 'power2.out' }, start + 0.04)
        .to(fronts[i], { rotationY: 0, duration: 0.11, ease: 'power2.in' }, start + 0.2)
    })
    tl.to({}, { duration: 0.16 })
  }
}

/* ---------- The clip ---------- */
{
  const BEAT = 0.45, LONG = 8.1, FLIGHT = 1.9, HIGH = 480, LOW = 640
  const svg = $('#juggler'), scrub = $('#scrub'), button = $('#clipplay'), time = $('#cliptime'), speeds = $$('.speeds button'), bits = $$('.bit')
  svg.innerHTML = `<rect width="1600" height="900" fill="#efb443"/><path d="M0 790H1600V900H0Z" fill="#d99a2b"/>
    <path d="M690 900L716 470Q730 436 800 436T884 470L910 900Z" fill="#22345c"/><rect x="768" y="380" width="64" height="80" rx="24" fill="#a5653f"/><circle cx="800" cy="318" r="84" fill="#b87650"/><path d="M714 312C706 216 760 196 812 204S896 250 886 316C860 282 800 268 762 270Q730 280 714 312Z" fill="#2b2422"/><path d="M768 330v8M832 330v8" stroke="#2b2422" stroke-width="12" stroke-linecap="round"/><path d="M780 366q20 14 40 0" fill="none" stroke="#2b2422" stroke-width="7" stroke-linecap="round"/>
    <path class="arm" fill="none" stroke="#2c4274" stroke-width="54" stroke-linecap="round" stroke-linejoin="round"/><path class="arm" fill="none" stroke="#2c4274" stroke-width="54" stroke-linecap="round" stroke-linejoin="round"/>
    <circle class="palm" r="36" fill="#b87650"/><circle class="palm" r="36" fill="#b87650"/>
    <circle class="ball" r="40" fill="#de3426"/><circle class="ball" r="40" fill="#f7f7f7"/><circle class="ball" r="40" fill="#1f4d3a"/>
    ${[
      ['M700 104C770 50 930 60 940 128S820 214 720 184 650 120 730 92', 'M500 250C540 210 590 176 650 158M592 146l58 12-30 50', 'throw the next one', 'when this is up here', 70, 316],
      ['M470 700C500 610 1090 600 1130 690S900 806 640 790 440 740 500 670', 'M1210 560C1190 590 1170 616 1140 642M1192 640l-54 4 10-52', 'hands stay low,', 'eyes look up', 1180, 480],
    ].map(([ring, arrow, a, b, x, y]) => `<g class="note"><g fill="none" stroke="#de3426" stroke-width="10" stroke-linecap="round" stroke-linejoin="round"><path d="${ring}"/><path d="${arrow}"/></g><g font-family="Kalam" font-size="60" fill="#17191c"><text x="${x}" y="${y}">${a}</text><text x="${x}" y="${y + 64}">${b}</text></g></g>`).join('')}`
  const arms = $$('.arm', svg), palms = $$('.palm', svg), balls = $$('.ball', svg), notes = $$('.note', svg)
  const lerp = (a, b, u) => a + (b - a) * u, soft = (u) => (1 - Math.cos(Math.PI * u)) / 2, mod = (a, b) => ((a % b) + b) % b
  const inside = (h) => 800 + (h ? 120 : -120), outside = (h) => 800 + (h ? 260 : -260)

  const hand = (h, b) => {
    const s = b - (2 * Math.floor((b - h) / 2) + h), empty = 3 - FLIGHT - 0.2
    if (s < empty) return [lerp(inside(h), outside(h), soft(s / empty)), LOW - 18 * Math.sin((Math.PI * s) / empty)]
    const u = (s - empty) / (2 - empty)
    return [lerp(outside(h), inside(h), soft(u)), LOW + 74 * Math.sin(Math.PI * u)]
  }
  // Three balls: each one is thrown on every third beat, always from the other hand.
  const ball = (k, b) => {
    const n = 3 * Math.floor((b - k) / 3) + k, s = b - n, from = mod(n, 2), flight = 1 + 3 - FLIGHT - 0.2
    if (s >= flight) { const [x, y] = hand(1 - from, b); return [x, y - 40] }
    const u = s / flight
    return [lerp(inside(from), outside(1 - from), u), LOW - 40 - 4 * HIGH * u * (1 - u)]
  }
  const film = $('#film'), brush = film.getContext('2d')
  let now = 0, speed = 1, plays = false

  function draw() {
    const b = now / BEAT
    palms.forEach((p, h) => {
      const [x, y] = hand(h, b), side = h ? 1 : -1
      p.setAttribute('cx', x); p.setAttribute('cy', y)
      arms[h].setAttribute('d', `M${800 + side * 74} 492Q${800 + side * 250} ${660 + (y - LOW) * 0.4} ${x + side * 16} ${y + 8}`)
    })
    balls.forEach((el, k) => { const [x, y] = ball(k, b); el.setAttribute('cx', x); el.setAttribute('cy', y) })
    const on = [now > 1.5 && now < 3.9, now > 5 && now < 7.5]
    notes.forEach((n, i) => { n.style.visibility = on[i] ? 'visible' : 'hidden'; bits[i].classList.toggle('on', on[i]) })
    scrub.value = (now / LONG) * 1000
    time.textContent = `0:0${now.toFixed(1)}`
  }
  const run = (yes) => {
    plays = yes
    button.classList.toggle('rests', !yes)
    button.setAttribute('aria-label', yes ? 'Pause the clip' : 'Play the clip')
  }
  const strip = () => {
    const w = (film.width = film.clientWidth * 2), h = (film.height = 104), one = 170
    for (let i = 0; i * one < w; i++) {
      const b = ((i * one) / w) * (LONG / BEAT)
      brush.fillStyle = i % 2 ? '#e9ab38' : '#efb443'
      brush.fillRect(i * one, 0, one, h)
      brush.save(); brush.translate(i * one + one / 2 - 800 * 0.115, 0); brush.scale(0.115, 0.115)
      brush.fillStyle = '#22345c'; brush.fillRect(700, 450, 200, 500)
      brush.fillStyle = '#b87650'; brush.beginPath(); brush.arc(800, 318, 84, 0, 7); brush.fill()
      ;['#de3426', '#f7f7f7', '#1f4d3a'].forEach((c, k) => { const [x, y] = ball(k, b); brush.fillStyle = c; brush.beginPath(); brush.arc(x, y, 44, 0, 7); brush.fill() })
      brush.restore()
    }
  }
  let isSeen = false, touched = false
  gsap.ticker.add((_, ms) => { if (plays && isSeen) { now = (now + (Math.min(ms, 100) / 1000) * speed) % LONG; draw() } })
  scrub.addEventListener('input', () => { touched = true; run(false); now = Math.min(LONG - 0.01, (scrub.value / 1000) * LONG); draw() })
  button.addEventListener('click', () => { touched = true; run(!plays) })
  speeds.forEach((s) => s.addEventListener('click', () => { speed = +s.dataset.speed; press(speeds, s); touched = true; run(true) }))
  bits.forEach((b) => b.addEventListener('click', () => { now = +b.dataset.at + 0.01; touched = true; draw() }))
  new IntersectionObserver(([e]) => { isSeen = e.isIntersecting; if (isSeen && !touched && !calm) run(true) }, { threshold: 0.3 }).observe(svg)
  run(false); draw(); strip()
  addEventListener('resize', strip)
}

/* ---------- Hide the notes ---------- */
{
  const film = mount($('#volcano'), scenes.volcano).progress(scenes.volcano.still)
  $$('#volcano > text').forEach((t) => t.remove())
  const labels = $('#labels')
  labels.innerHTML = [
    ['ash cloud', 1080, 116, 'M1070 100C1040 100 1010 104 978 116'], ['crater', 420, 330, 'M600 316C650 310 700 316 752 332'], ['lava', 1190, 470, 'M1180 456C1140 460 1090 474 1046 500'],
    ['main vent', 330, 560, 'M600 548C660 544 720 552 778 572'], ['magma chamber', 1080, 880, 'M1070 862C1040 860 1010 856 980 846'], ['layers of ash', 90, 886, 'M330 838C350 810 380 784 420 762'],
  ].map(([t, x, y, d]) => `<g><path d="${d}" fill="none" stroke="#1f3fa8" stroke-width="8" stroke-linecap="round"/><text x="${x}" y="${y}">${t}</text></g>`).join('')
  const hide = $('#hide'), words = $$('text', labels), lines = $$('path', labels)
  hide.addEventListener('click', () => {
    const isHidden = hide.getAttribute('aria-pressed') !== 'true', t = calm ? 0 : 1
    hide.setAttribute('aria-pressed', isHidden)
    hide.textContent = isHidden ? 'Show my notes' : 'Hide my notes'
    gsap.to(words, { opacity: isHidden ? 0 : 1, duration: 0.22 * t, stagger: (isHidden ? 0.03 : 0.09) * t, overwrite: true })
    gsap.to(lines, { drawSVG: isHidden ? '0%' : '100%', duration: (isHidden ? 0.2 : 0.4) * t, stagger: (isHidden ? 0.03 : 0.09) * t, ease: 'power2.inOut', overwrite: true })
  })
  if (!calm) new IntersectionObserver(([e]) => film.paused(!e.isIntersecting)).observe($('#recall'))
}

/* ---------- Paper ---------- */
{
  const kinds = $$('.kinds button')
  kinds.forEach((b) => b.addEventListener('click', () => { $('#paper').className = `paper ${b.dataset.paper}`; press(kinds, b) }))
}

/* ---------- A pen for the page itself ---------- */
{
  const pens = $('#pens'), button = $('#pen'), choices = $$('[data-pen]')
  const lines = []
  let pad, pen = PENS.blue

  function line(e, part) {
    let layer = $(':scope > .layer', part)
    if (!layer) {
      layer = document.createElementNS('http://www.w3.org/2000/svg', 'svg')
      layer.setAttribute('class', 'layer')
      layer.setAttribute('aria-hidden', 'true')
      part.append(layer)
    }
    const shown = pen === PENS.blue && part.classList.contains('cover') ? { ...pen, fill: '#cfe0ff' } : pen
    lines.push(write(layer, e, shown, (p) => { const box = layer.getBoundingClientRect(); return [p.clientX - box.left, p.clientY - box.top] }))
  }

  const toggle = (on) => {
    pens.classList.toggle('is-on', on)
    button.setAttribute('aria-pressed', on)
    $('span', button).textContent = on ? 'Done' : 'Write on this page'
    pad?.remove()
    pad = null
    if (!on) return
    pad = document.createElement('div')
    pad.className = 'pad'
    pad.addEventListener('pointerdown', (e) => {
      if (e.button) return
      e.preventDefault()
      const part = document.elementsFromPoint(e.clientX, e.clientY).map((el) => el.closest('[data-ink]')).find(Boolean)
      if (part) line(e, part)
    })
    document.body.append(pad)
  }
  button.addEventListener('click', () => toggle(!pad))
  // On the paper a mouse or a pen writes at once.
  $('#paper').addEventListener('pointerdown', (e) => {
    if (e.button || e.pointerType === 'touch' || e.target.closest('button, h2, p')) return
    e.preventDefault()
    line(e, e.currentTarget)
  })
  new IntersectionObserver(([e]) => pens.classList.toggle('slim', e.intersectionRatio < 0.5), { threshold: 0.5 }).observe($('#desk'))
  // The tablet at the top can be written on without it, and needs the room.
  new IntersectionObserver(([e]) => pens.classList.toggle('waits', e.isIntersecting)).observe($('.hero'))
  $('#take').addEventListener('click', () => toggle(true))
  choices.forEach((c) => c.addEventListener('click', () => { pen = PENS[c.dataset.pen]; press(choices, c) }))
  $('#undo').addEventListener('click', () => lines.pop()?.remove())
  $('#clear').addEventListener('click', () => lines.splice(0).forEach((l) => l.remove()))
  addEventListener('keydown', (e) => {
    if (!pad) return
    if (e.key === 'Escape') toggle(false)
    if (e.key === 'z' && (e.ctrlKey || e.metaKey)) { e.preventDefault(); lines.pop()?.remove() }
  })
}

// The last part changes its height with the fonts.
document.fonts.ready.then(() => ScrollTrigger.refresh())
