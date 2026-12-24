// The demo at the top: the tab turns the video into a page, Done goes back to it.
const demo = document.getElementById('demo')
const hint = document.getElementById('hint')
const edge = document.getElementById('edge')
const done = document.getElementById('done')
const calm = matchMedia('(prefers-reduced-motion: reduce)').matches
let first

function show(isPage, byHand) {
  if (byHand) clearTimeout(first)
  demo.classList.toggle('is-page', isPage)
  edge.inert = isPage
  done.inert = !isPage
  hint.textContent = isPage ? 'The video waits. Tap Done to go on.' : 'Something matters? Tap the red tab.'
  if (byHand) (isPage ? done : edge).focus({ preventScroll: true })
}

edge.addEventListener('click', () => show(true, true))
done.addEventListener('click', () => show(false, true))
show(calm, false)
// Shows itself once, for everybody who only looks.
if (!calm) first = setTimeout(() => show(true, false), 3800)

const hide = document.getElementById('hide')
hide.addEventListener('click', () => {
  const isHidden = document.getElementById('recall').classList.toggle('is-hidden')
  hide.textContent = isHidden ? 'Show the notes' : 'Hide the notes'
  hide.setAttribute('aria-pressed', isHidden)
})
