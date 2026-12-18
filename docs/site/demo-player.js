(() => {
  'use strict';
  const preference = window.matchMedia('(prefers-reduced-motion: reduce)');
  document.querySelectorAll('[data-project-demo]').forEach(figure => {
    const image = figure.querySelector('[data-demo-image]');
    const button = figure.querySelector('[data-demo-toggle]');
    const status = figure.querySelector('[data-demo-status]');
    if (!image || !button) return;
    let playing = false;
    let userChoice = false;
    function display(next, announce = false) {
      playing = next;
      image.src = next ? image.dataset.demoGif : image.dataset.demoPoster;
      figure.dataset.playing = String(next);
      button.textContent = next ? 'Pause loop Ⅱ' : userChoice ? 'Resume loop ▶' : 'Play 30s loop ▶';
      button.setAttribute('aria-label', next ? 'Pause the 30-second demo animation' : 'Play the 30-second demo animation');
      if (announce && status) status.textContent = next ? 'Animation playing. The 30-second recording repeats.' : 'Animation paused. A static poster is shown.';
    }
    button.hidden = false;
    display(!preference.matches);
    button.addEventListener('click', () => { userChoice = true; display(!playing, true); });
    preference.addEventListener('change', event => {
      if (event.matches) display(false, true);
      else if (!userChoice) display(true);
    });
  });
})();
