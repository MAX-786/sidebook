// The videos on this page are drawn, 1600 by 1000. Every scene knows its picture, how it moves, and what somebody wrote about it.
const { gsap } = window
let count = 0

const title = (text, sub, ink = '#fff', soft = '#ffffffa6') =>
  `<text x="64" y="100" fill="${ink}" font-size="48" font-weight="600">${text}</text><text x="64" y="152" fill="${soft}" font-size="31">${sub}</text>`

/* ---------- Cooking ---------- */
const CUTS = 6
const cutAt = (i) => 480 + i * 80
const cook = {
  name: 'Cooking', book: 'Kitchen', cover: '#9E4036', still: 0.62, from: 0.1, good: [0.2, 0.88], minutes: '12:40', heading: 'Carrots, even slices',
  side: ['claw grip:', 'finger tips in,', 'knuckles lead'],
  below: ['the tip of the knife stays on the board', 'slow is fine, even is the point'], mark: 0,
  marks: '<path d="M880 372C1010 330 1120 420 1110 520S960 672 850 622 780 410 912 366"/><path d="M1330 250C1270 262 1190 300 1128 372M1132 318l-8 58 58-10"/>', marksInk: '#de3426',
  art: (id) => `
    <rect width="1600" height="1000" fill="#3f7568"/>
    <g stroke="#ffffff14" stroke-width="4"><path d="M0 250H1600M0 750H1600M400 0V250M1200 0V250M800 0V250M200 750V1000M1000 750V1000"/></g>
    <rect x="176" y="196" width="1250" height="650" rx="52" fill="#00000030"/>
    <rect x="170" y="180" width="1250" height="650" rx="52" fill="#e6bd87"/>
    <g fill="none" stroke="#cf9f64" stroke-width="5" opacity=".6"><path d="M230 290C600 270 900 320 1360 288M230 400C500 420 1000 380 1360 404M230 690C640 670 880 720 1360 694M230 770C520 780 1000 750 1360 772"/></g>
    <circle cx="1340" cy="260" r="26" fill="#3f7568"/>
    <g class="rest">${[...Array(CUTS)].map((_, i) => `<g class="slice"><ellipse rx="30" ry="${38 + i * 6}" fill="#e2701b"/><ellipse rx="20" ry="${26 + i * 5}" fill="#f7a14a"/></g>`).join('')}</g>
    <clipPath id="${id}c"><rect class="cut" x="480" y="0" width="1300" height="1000"/></clipPath>
    <g class="carrot" clip-path="url(#${id}c)">
      <path d="M1170 470C1230 400 1310 400 1350 340M1180 500C1260 480 1330 500 1400 460M1175 530C1240 560 1320 560 1380 610" stroke="#5d9445" stroke-width="26" stroke-linecap="round" fill="none"/>
      <path d="M400 500C520 468 900 424 1130 412Q1206 420 1206 500T1130 590C900 578 520 532 400 500Z" fill="#ef7f22"/>
      <path d="M640 474l8 30M760 540l-6-26M900 446l6 34M1010 566l-8-34M1090 430l4 28" stroke="#c9600f" stroke-width="7" stroke-linecap="round"/>
    </g>
    <g class="hand"><path d="M250 560C420 640 560 760 700 1060L460 1100C400 900 300 760 150 640Z" fill="#26364f"/>
      <path d="M150 400C300 400 380 480 372 580S240 700 160 640Z" fill="#b87650"/>
      ${[396, 450, 504, 558].map((y, i) => `<rect x="${[38, 26, 30, 50][i]}" y="${y}" width="${[170, 190, 186, 160][i]}" height="54" rx="27" fill="#c5835b" stroke="#a5653f" stroke-width="4"/>`).join('')}</g>
    <g class="knife"><path d="M0 -270L0 210H-104V-150C-104 -220 -60 -262 0 -270Z" transform="translate(10 512)" fill="#00000026"/>
      <path d="M0 -280L0 200H-104V-160C-104 -230 -60 -272 0 -280Z" transform="translate(0 500)" fill="#e9eef0"/><path d="M-12 -262V190" transform="translate(0 500)" stroke="#fff" stroke-width="10"/>
      <rect x="-98" y="700" width="72" height="330" rx="30" fill="#2b2422"/><circle cx="-62" cy="770" r="9" fill="#b9a58f"/><circle cx="-62" cy="880" r="9" fill="#b9a58f"/></g>
    ${title('Carrots, even slices', 'knife skills, part 3')}`,
  play(q) {
    const tl = gsap.timeline({ repeat: -1 })
    gsap.set(q('.slice'), { opacity: 0 })
    tl.set(q('.knife'), { x: cutAt(0), y: -46 }).set(q('.hand'), { x: cutAt(0) }).set(q('.cut'), { attr: { x: cutAt(0) } }).set(q('.rest'), { x: 0, opacity: 1 })
    tl.fromTo(q('.carrot'), { x: 900 }, { x: 0, duration: 0.5, ease: 'power3.out' })
    q('.slice').forEach((slice, i) => {
      tl.set(slice, { x: cutAt(i) - 20, y: 500, rotation: 0, opacity: 0 }, 0)
      const at = 0.7 + i * 0.66
      tl.to(q('.knife'), { y: 14, duration: 0.13, ease: 'power2.in' }, at)
        .set(slice, { opacity: 1 }, at + 0.13)
        .to(slice, { x: 240 + i * 58, y: 500 + (i % 2 ? 22 : -18), rotation: i * 23 - 50, duration: 0.42, ease: 'power3.out' }, at + 0.15)
        .to(q('.knife'), { y: -46, x: cutAt(Math.min(i + 1, CUTS - 1)), duration: 0.34, ease: 'power2.inOut' }, at + 0.24)
      if (i < CUTS - 1) tl.to(q('.hand'), { x: cutAt(i + 1), duration: 0.34, ease: 'power2.inOut' }, at + 0.24).set(q('.cut'), { attr: { x: cutAt(i + 1) } }, at + 0.14)
    })
    return tl.to(q('.rest'), { x: -260, opacity: 0, duration: 0.45, ease: 'power2.in' }, '+=0.5').to(q('.carrot'), { x: 900, duration: 0.45, ease: 'power2.in' }, '<')
  },
}

/* ---------- Maths ---------- */
const X = (x) => 800 + x * 260
const Y = (y) => 800 - y * 190
const maths = {
  name: 'Maths', book: 'Calculus', cover: '#94680F', still: 0.8, from: 0, good: [0, 1], minutes: '18:05', heading: 'What is a derivative?',
  side: ['slope = 2x', 'flat at the bottom:', 'slope 0, minimum'],
  below: ['left of it the curve falls, right of it it climbs', 'same thing with x³ tomorrow'], mark: 0,
  marks: '<path d="M744 806C730 748 826 722 868 772S842 868 786 858 736 822 756 772"/><path d="M1080 900C1010 900 950 876 894 838M948 838l-58-4 26 50"/>', marksInk: '#ffd23f',
  art: () => `
    <rect width="1600" height="1000" fill="#264a3e"/>
    <g stroke="#ffffff12" stroke-width="3">${[...Array(13)].map((_, i) => `<path d="M${20 + i * 130} 200V1000"/>`).join('')}${[...Array(8)].map((_, i) => `<path d="M0 ${230 + i * 95}H1600"/>`).join('')}</g>
    <path d="M120 800H1480M800 960V210" stroke="#ffffff80" stroke-width="5"/>
    <path d="M${[...Array(61)].map((_, i) => { const x = -1.74 + i * 0.058; return `${X(x).toFixed(1)} ${Y(x * x).toFixed(1)}` }).join('L')}" fill="none" stroke="#f4f1e6" stroke-width="11" stroke-linecap="round" stroke-linejoin="round"/>
    <path class="tangent" stroke="#ffb95c" stroke-width="9" stroke-linecap="round"/><path class="drop" stroke="#ffffff80" stroke-width="4" stroke-dasharray="4 14" stroke-linecap="round"/>
    <circle class="dot" r="19" fill="#ffb95c"/>
    <text class="says" x="1536" y="100" text-anchor="end" fill="#ffb95c" font-size="48" font-weight="600"></text>
    ${title('What is a derivative?', 'the slope of x², at one point')}`,
  play(q) {
    const at = { x: -1.45 }
    const draw = () => {
      const { x } = at, y = x * x, d = 0.85 / Math.hypot(1, 1.46 * x)
      q('.tangent')[0].setAttribute('d', `M${X(x - d)} ${Y(y - 2 * x * d)}L${X(x + d)} ${Y(y + 2 * x * d)}`)
      q('.drop')[0].setAttribute('d', `M${X(x)} ${Y(y)}V800`)
      gsap.set(q('.dot'), { attr: { cx: X(x), cy: Y(y) } })
      q('.says')[0].textContent = `slope ${(2 * x).toFixed(1).replace('-0.0', '0.0').replace('-', '–')}`
    }
    draw()
    return gsap.timeline({ repeat: -1, onUpdate: draw }).to(at, { x: 1.45, duration: 4, ease: 'sine.inOut' }).to(at, { x: -1.45, duration: 4, ease: 'sine.inOut' })
  },
}

/* ---------- Drawing ---------- */
const drawing = {
  name: 'Drawing', book: 'Drawing', cover: '#22345C', still: 0.86, from: 0.3, good: [0.62, 1], minutes: '24:31', heading: 'One point perspective',
  side: ['horizon = my', 'eye level', 'one point for all'],
  below: ['draw light first, press later', 'only the front of the house is not slanted'], mark: 0,
  marks: '<path d="M770 380C840 360 880 430 850 474S740 500 734 438 780 372 836 388"/><path d="M1000 226C960 260 920 300 878 356M882 300l-8 62 56-26"/>', marksInk: '#de3426',
  art: () => `
    <rect width="1600" height="1000" fill="#efe7d8"/>
    <g fill="none" stroke-linecap="round" stroke-linejoin="round">
      <g class="shade" stroke="none"><path d="M420 270L600 346V604L420 760Z" fill="#2b2b2b22"/><path d="M1180 320L1010 371V601L1180 740Z" fill="#2b2b2b18"/><path d="M300 1000L800 430L1300 1000Z" fill="#2b2b2b10"/></g>
      <g stroke="#e0762f" stroke-width="4"><path class="l" d="M0 430H1600"/><path class="l" d="M420 270L800 430"/><path class="l" d="M420 760L800 430"/><path class="l" d="M1180 320L800 430"/><path class="l" d="M1180 740L800 430"/></g>
      <g stroke="#2b2b2b" stroke-width="8"><path class="l" d="M300 1000L800 430L1300 1000"/><path class="l" d="M120 760V270H420V760Z"/><path class="l" d="M420 270L600 346V604L420 760"/><path class="l" d="M1480 740V320H1180V740Z"/><path class="l" d="M1180 320L1010 371V601L1180 740"/></g>
      <g stroke="#2b2b2b" stroke-width="6"><path class="l" d="M180 760V600H280V760M170 350H250V450H170ZM300 350H380V450H300Z"/><path class="l" d="M470 380L530 398V492L470 502ZM1130 420L1070 432V512L1130 524Z"/><path class="l" d="M1240 400H1320V490H1240ZM1360 400H1440V490H1360ZM1290 740V590H1380V740"/><path class="l" d="M800 1000V880M800 800V720M800 660V610M800 570V540"/></g>
    </g>
    <circle class="point" cx="800" cy="430" r="13" fill="#e0762f"/>
    ${title('One point perspective', 'a street, step by step', '#2b2b2b', '#2b2b2b99')}`,
  play(q) {
    return gsap.timeline({ repeat: -1, repeatDelay: 1.6 })
      .fromTo(q('.l'), { drawSVG: '0%' }, { drawSVG: '100%', duration: 0.85, stagger: 0.42, ease: 'power2.inOut' })
      .fromTo(q('.shade'), { opacity: 0 }, { opacity: 1, duration: 0.8 }, '-=0.3')
  },
}

/* ---------- Code ---------- */
const k = (t, c) => `<tspan fill="${c}">${t}</tspan>`
const LINES = [
  `${k('def', '#ff8f7a')} ${k('fact', '#8ab8ff')}(n):`,
  `    ${k('if', '#ff8f7a')} n == ${k('0', '#ffc66b')}:`,
  `        ${k('return', '#ff8f7a')} ${k('1', '#ffc66b')}`,
  `    ${k('return', '#ff8f7a')} n * ${k('fact', '#8ab8ff')}(n - ${k('1', '#ffc66b')})`,
]
const code = {
  name: 'Code', book: 'Python', cover: '#6A2C46', still: 0.6, from: 0.22, good: [0.46, 1], minutes: '9:48', heading: 'Recursion in Python',
  side: ['without n == 0', 'it never stops!', 'the exit comes 1st'],
  below: ['every call waits for the next one', 'same idea for folders inside folders'], mark: 0,
  marks: '<path d="M196 372C420 330 640 340 640 402S420 492 236 470 150 392 300 358"/><path d="M880 300C810 300 740 326 676 366M692 312l-20 58 60 2"/>', marksInk: '#ffd23f',
  art: (id) => `
    <rect width="1600" height="1000" fill="#1d2029"/><rect y="190" width="96" height="810" fill="#171a21"/>
    <g font-family="ui-monospace, Consolas, Menlo, monospace" font-size="50" fill="#e8e9ee" xml:space="preserve">
      ${LINES.map((l, i) => `<text x="62" y="${330 + i * 92}" text-anchor="end" fill="#5b6070" font-size="38">${i + 1}</text><clipPath id="${id}l${i}"><rect class="type" x="130" y="${270 + i * 92}" width="900" height="90"/></clipPath><text x="136" y="${330 + i * 92}" clip-path="url(#${id}l${i})" style="white-space:pre">${l}</text>`).join('')}
      ${[4, 3, 2, 1, 0].map((n, i) => `<g class="call"><rect x="1130" y="${808 - i * 122}" width="390" height="104" rx="18" fill="${['#2f4a7d', '#36568f', '#3d63a3', '#4570b8', '#de7a2c'][i]}"/><text x="1170" y="${876 - i * 122}" font-size="46">fact(${n})</text><text class="back" x="1484" y="${876 - i * 122}" text-anchor="end" font-size="46" fill="#ffd98f">${[24, 6, 2, 1, 1][i]}</text></g>`).join('')}
    </g>
    ${title('Recursion in Python', 'a function that calls itself')}`,
  play(q) {
    const tl = gsap.timeline({ repeat: -1, repeatDelay: 1.4 })
    q('.type').forEach((r, i) => tl.fromTo(r, { attr: { width: 0 } }, { attr: { width: 900 }, duration: 0.75, ease: 'steps(26)' }, i * 0.62))
    tl.fromTo(q('.call'), { opacity: 0, y: -50 }, { opacity: 1, y: 0, duration: 0.32, stagger: 0.34, ease: 'power3.out' }, 2.7)
    return tl.fromTo(q('.back'), { opacity: 0 }, { opacity: 1, duration: 0.2, stagger: { each: 0.34, from: 'end' } }, 4.6)
  },
}

/* ---------- Piano ---------- */
const W = 1600 / 14
const ladder = (dy) => [1, 2, 3, 1, 2, 3, 4, 5].map((n, i) => `<g transform="translate(${(3 + i) * W + 12} ${580 - 150 * i + dy})"><rect width="${W - 26}" height="120" rx="12"/><text x="${(W - 26) / 2}" y="78" fill="#5a3703" font-size="46" text-anchor="middle">${n}</text></g>`).join('')
const piano = {
  name: 'Piano', book: 'Piano', cover: '#1F4D3A', still: 0.3, from: 0, good: [0, 1], minutes: '7:22', heading: 'C major, one octave',
  side: ['1 2 3 1 2 3 4 5', 'thumb goes under', 'after E, not F'],
  below: ['down again: 5 4 3 2 1 3 2 1', 'the 3rd finger goes over the thumb'], mark: 1,
  marks: '<path d="M690 366C760 330 836 372 822 440S700 506 672 440 706 348 790 364"/><path d="M470 330C530 330 590 350 640 384M590 336l54 50-62 14"/>', marksInk: '#de3426',
  art: (id) => `
    <rect width="1600" height="1000" fill="#141b2d"/><clipPath id="${id}a"><rect y="196" width="1600" height="504"/></clipPath>
    <g clip-path="url(#${id}a)"><g class="fall" fill="#ffb95c">${ladder(0)}${ladder(-1200)}</g></g>
    <g fill="#f4f4f2">${[...Array(14)].map((_, i) => `<rect x="${i * W}" y="704" width="${W - 3}" height="296" rx="8"/>`).join('')}</g>
    <g fill="#ffb95c">${[...Array(8)].map((_, i) => `<rect class="lit" x="${(3 + i) * W}" y="704" width="${W - 3}" height="296" rx="8" opacity="0"/>`).join('')}</g>
    <g fill="#17191c">${[...Array(13)].map((_, i) => ([2, 6].includes((i + 4) % 7) ? '' : `<rect x="${(i + 1) * W - 32}" y="704" width="64" height="182" rx="6"/>`)).join('')}</g>
    <rect y="697" width="1600" height="7" fill="#e07a10"/>
    ${title('C major, one octave', 'right hand, finger numbers on the notes')}`,
  play(q) {
    const tl = gsap.timeline({ repeat: -1 }).fromTo(q('.fall'), { y: 0 }, { y: 1200, duration: 9.6, ease: 'none' }, 0)
    q('.lit').forEach((key, i) => tl.set(key, { opacity: 1 }, i * 1.2 + 0.01).set(key, { opacity: 0 }, i * 1.2 + 0.96))
    return tl
  },
}

/* ---------- Geography ---------- */
const puffs = [[800, 236, 74], [716, 190, 82], [884, 176, 90], [790, 128, 96], [640, 142, 66], [968, 130, 70]]
const volcano = {
  name: 'Geography', book: 'Geography', cover: '#1D5C66', still: 0.5, minutes: '15:10', heading: 'Inside a volcano',
  side: ['ash and lava, in', 'turns: that makes', 'the layers'],
  below: ['magma is below, lava is above the ground', 'gas pushes, like in a shaken bottle'], mark: 0,
  marks: '<path d="M660 800C740 750 920 750 960 820S820 930 700 900 600 830 720 780"/>', marksInk: '#1f3fa8',
  art: (id) => `
    <rect width="1600" height="1000" fill="#f3d3a6"/><circle cx="1330" cy="250" r="92" fill="#f8e6c2"/>
    <g class="ash" fill="#6d6468">${puffs.map(([x, y, r]) => `<circle cx="${x}" cy="${y}" r="${r}"/>`).join('')}</g>
    <path d="M0 640C240 610 400 600 480 560L720 330H880L1110 560C1200 600 1370 620 1600 640V1000H0Z" fill="#7b4a38"/>
    <path d="M0 700C260 680 440 670 540 610L726 400H874L1050 610C1160 670 1340 680 1600 700V1000H0Z" fill="#a4694c"/>
    <path d="M0 760C300 744 500 730 600 660L736 480H864L1000 660C1100 730 1300 744 1600 760V1000H0Z" fill="#8a5540"/>
    <path d="M0 820C300 806 520 800 650 720L750 560H850L950 720C1080 800 1300 806 1600 820V1000H0Z" fill="#b98062"/>
    <clipPath id="${id}v"><path d="M770 330H830L842 760C980 780 1010 850 960 900S640 950 610 880 640 780 758 760Z"/></clipPath>
    <path d="M770 330H830L842 760C980 780 1010 850 960 900S640 950 610 880 640 780 758 760Z" fill="#e8501f"/>
    <path d="M836 620L1010 470L1032 492L842 676Z" fill="#e8501f"/>
    <g clip-path="url(#${id}v)" fill="#ffb347">${[...Array(9)].map((_, i) => `<circle class="gas" cx="${770 + ((i * 37) % 62)}" cy="860" r="${9 + (i % 3) * 5}"/>`).join('')}</g>
    <path class="lava" d="M826 336C880 390 900 420 960 474S1040 548 1090 566" fill="none" stroke="#e8501f" stroke-width="26" stroke-linecap="round"/>
    ${title('Inside a volcano', 'where the pressure comes from', '#4a2c20', '#4a2c20b0')}`,
  play(q) {
    const tl = gsap.timeline({ repeat: -1 })
    q('.gas').forEach((g, i) => tl.fromTo(g, { y: 0 }, { y: -560, duration: 2.4, ease: 'power1.in' }, i * 0.36))
    tl.fromTo(q('.lava'), { drawSVG: '0%' }, { drawSVG: '100%', duration: 3.4, ease: 'power1.inOut' }, 0).to(q('.lava'), { drawSVG: '100% 100%', duration: 1.4, ease: 'power1.in' }, 3.9)
    return tl.fromTo(q('.ash circle'), { scale: 0.86, transformOrigin: '50% 50%' }, { scale: 1.08, duration: 2.6, yoyo: true, repeat: 1, stagger: 0.05, ease: 'sine.inOut' }, 0)
  },
}

export const scenes = { cook, maths, drawing, code, piano, volcano }

/** Puts the picture of a scene into an <svg>, and gives back its timeline, which stands still. */
export function mount(svg, scene) {
  svg.setAttribute('viewBox', '0 0 1600 1000')
  svg.innerHTML = scene.art(`s${count++}`)
  return scene.play((s) => [...svg.querySelectorAll(s)]).pause(0)
}

/** A finished page: the picture, and the handwriting around it. */
export function sheet(el, scene) {
  const line = (t, x, y, ink) => `<text x="${x}" y="${y}" fill="${ink}">${t}</text>`
  el.innerHTML = `<svg viewBox="0 0 1600 1000" role="img" aria-label="A page of notes about: ${scene.heading}">
    <rect width="1600" height="1000" fill="#fff"/><path d="${[...Array(16)].map((_, i) => `M0 ${70 + i * 62}H1600`).join('')}" stroke="#dfe2e5" stroke-width="2.5"/>
    <svg class="shot" x="54" y="54" width="984" height="615"></svg>
    <svg x="54" y="54" width="984" height="615" viewBox="0 0 1600 1000"><g fill="none" stroke="${scene.marksInk}" stroke-width="13" stroke-linecap="round" stroke-linejoin="round">${scene.marks}</g></svg>
    <g font-family="Kalam" font-size="56">${scene.side.map((t, i) => line(t, 1080, 122 + i * 62, i ? '#1f3fa8' : '#c92c24')).join('')}
    <rect x="50" y="${762 + scene.mark * 62}" width="520" height="30" fill="#ffd23f99"/>${scene.below.map((t, i) => line(t, 58, 788 + i * 62, '#1f3fa8')).join('')}</g></svg>`
  mount(el.querySelector('.shot'), scene).progress(scene.still)
}
