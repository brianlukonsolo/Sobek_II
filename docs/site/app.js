(() => {
  'use strict';
  const $ = selector => document.querySelector(selector);
  const sampleUrl = new URL('sample.csv', document.currentScript.src);
  const NS = 'http://www.w3.org/2000/svg';
  const state = { bars: [], sample: '', name: 'EURUSD · 5-minute candles', sampleData: true };

  function node(tag, attrs = {}, text = '') {
    const element = document.createElementNS(NS, tag);
    for (const [key, value] of Object.entries(attrs)) element.setAttribute(key, String(value));
    if (text) element.textContent = text;
    return element;
  }

  function parseCsv(text) {
    const rows = text.replace(/^\uFEFF/, '').split(/\r\n|\r|\n/);
    const bars = [], seen = new Set();
    for (let i = 0; i < rows.length; i++) {
      const line = rows[i].trim();
      if (!line) continue;
      const fields = line.split(',').map(value => value.trim());
      const error = message => { throw new Error(`Line ${i + 1}: ${message}`); };
      if (fields.length !== 7) error('expected 7 fields: date,time,open,high,low,close,volume.');
      const date = /^(\d{4})\.(\d{2})\.(\d{2})$/.exec(fields[0]);
      const time = /^(\d{1,2}):(\d{2})$/.exec(fields[1]);
      if (!date || !time) error('use yyyy.MM.dd and HH:mm, without a header row.');
      const [year, month, day] = date.slice(1).map(Number);
      const [hour, minute] = time.slice(1).map(Number);
      const stamp = Date.UTC(year, month - 1, day, hour, minute);
      const parsed = new Date(stamp);
      if (month < 1 || month > 12 || hour > 23 || minute > 59 || parsed.getUTCFullYear() !== year || parsed.getUTCMonth() !== month - 1 || parsed.getUTCDate() !== day) error('invalid calendar date or time.');
      const values = fields.slice(2).map(Number);
      if (fields.slice(2).some(value => value === '') || values.some(value => !Number.isFinite(value))) error('prices and volume must be finite numbers.');
      const [open, high, low, close, volume] = values;
      if (!Number.isSafeInteger(volume) || volume < 0) error('volume must be a nonnegative whole number.');
      if (high < Math.max(open, close, low) || low > Math.min(open, close, high)) error('high and low must contain the open and close prices.');
      if (seen.has(stamp)) error('duplicate timestamp.');
      seen.add(stamp);
      bars.push({ date: fields[0], time: `${String(hour).padStart(2, '0')}:${String(minute).padStart(2, '0')}`, stamp, open, high, low, close, volume });
      if (bars.length > 2000) error('this browser preview is limited to 2,000 bars.');
    }
    if (bars.length < 2) throw new Error('Include at least two valid price rows.');
    return bars.sort((a, b) => a.stamp - b.stamp);
  }

  function option(index, bar) {
    const element = document.createElement('option');
    element.value = String(index);
    element.textContent = `${bar.date.slice(5)} ${bar.time}`;
    return element;
  }

  function updateExit(defaultIndex) {
    const entryIndex = Number($('#entry').value);
    const entry = state.bars[entryIndex];
    const previous = defaultIndex ?? Number($('#exit').value);
    const options = document.createDocumentFragment();
    state.bars.forEach((bar, index) => {
      if (index > entryIndex && bar.date === entry.date) options.append(option(index, bar));
    });
    $('#exit').replaceChildren(options);
    if ($('#exit').querySelector(`option[value="${previous}"]`)) $('#exit').value = String(previous);
    if (!$('#exit').options.length) {
      const empty = document.createElement('option');
      empty.value = '';
      empty.textContent = 'No later bar';
      $('#exit').append(empty);
    }
    updateComparison();
  }

  function apply(text, name, sampleData = false) {
    try {
      if (text.length > 1_000_000) throw new Error('Use a CSV smaller than 1 MB for this preview.');
      const bars = parseCsv(text);
      state.bars = bars; state.name = name; state.sampleData = sampleData;
      $('#csv-input').value = text;
      $('#csv-input').setAttribute('aria-invalid', 'false');
      $('#csv-status').classList.remove('error');
      $('#csv-status').textContent = `${bars.length} valid bars loaded in chronological order. Prices are displayed to 5 decimal places.`;
      $('#instrument-name').textContent = name;
      $('#data-label').textContent = sampleData ? 'REPOSITORY SAMPLE / SEPTEMBER 2017' : 'YOUR CSV / READ LOCALLY';
      $('#bar-count').textContent = String(bars.length);
      $('#high-value').textContent = Math.max(...bars.map(bar => bar.high)).toFixed(5);
      $('#low-value').textContent = Math.min(...bars.map(bar => bar.low)).toFixed(5);
      $('#date-range').textContent = `${bars[0].date} ${bars[0].time} → ${bars.at(-1).date} ${bars.at(-1).time}`;
      $('#entry').replaceChildren(...bars.map((bar, index) => option(index, bar)));
      $('#entry').value = '0';
      updateExit(Math.min(12, bars.length - 1));
    } catch (error) {
      $('#csv-input').setAttribute('aria-invalid', 'true');
      $('#csv-status').classList.add('error');
      $('#csv-status').textContent = `${error.message} The chart retains the last valid data.`;
    }
  }

  function updateComparison() {
    const entry = state.bars[Number($('#entry').value)];
    const rawExit = $('#exit').value;
    const exit = rawExit !== '' ? state.bars[Number(rawExit)] : undefined;
    if (!entry || !exit) {
      $('#price-change').textContent = '—';
      $('#comparison-status').textContent = 'No later bar on this date. Choose a different entry.';
      draw();
      return;
    }
    const difference = exit.close - entry.close;
    const adjusted = $('#side').value === 'buy' ? difference : -difference;
    $('#price-change').textContent = `${difference >= 0 ? '+' : ''}${difference.toFixed(5)}`;
    const verdict = Math.abs(difference) < 1e-10 ? 'Flat close price' : adjusted > 0 ? `${$('#side').value.toUpperCase()} favourable` : `${$('#side').value.toUpperCase()} unfavourable`;
    $('#comparison-status').textContent = `${verdict} · ${entry.time} → ${exit.time} · no trading costs included`;
    draw();
  }

  function draw() {
    const svg = $('#price-chart');
    const bars = state.bars;
    if (!bars.length) return;
    const width = Math.max(300, Math.round(svg.getBoundingClientRect().width));
    const height = width < 600 ? 265 : 350;
    svg.setAttribute('viewBox', `0 0 ${width} ${height}`);
    svg.setAttribute('aria-label', `${state.name}. ${bars.length} bars from ${bars[0].date} ${bars[0].time} to ${bars.at(-1).date} ${bars.at(-1).time}.`);
    const left = 12, right = width < 600 ? 63 : 77, top = 20, chartBottom = height - 83;
    const plotWidth = width - left - right;
    const low = Math.min(...bars.map(bar => bar.low)), high = Math.max(...bars.map(bar => bar.high));
    const range = Math.max(high - low, Math.abs(high) * 0.00001, 0.00001);
    const min = low - range * .08, max = high + range * .08;
    const y = price => top + (max - price) / (max - min) * (chartBottom - top);
    const x = index => left + (index + .5) * plotWidth / bars.length;
    const fragment = document.createDocumentFragment();
    for (let i = 0; i <= 4; i++) {
      const price = min + (max - min) * i / 4;
      fragment.append(node('line', { x1: left, x2: width - right, y1: y(price), y2: y(price), stroke: '#e0e5d4', 'stroke-width': 1 }));
      fragment.append(node('text', { x: width - right + 10, y: y(price) + 4, fill: '#5f7051', 'font-family': 'monospace', 'font-size': 9 }, price.toFixed(5)));
    }
    const entryIndex = Number($('#entry').value), exitIndex = $('#exit').value === '' ? null : Number($('#exit').value);
    if (exitIndex !== null && bars[entryIndex] && bars[exitIndex]) {
      fragment.append(node('rect', { x: x(entryIndex), y: top, width: Math.max(1, x(exitIndex) - x(entryIndex)), height: chartBottom - top, fill: '#d2b469', opacity: .12 }));
    }
    const step = plotWidth / bars.length, candleWidth = Math.max(.35, Math.min(step * .56, 12));
    const maxVolume = Math.max(1, ...bars.map(bar => bar.volume));
    if ($('#chart-mode').value === 'line') {
      fragment.append(node('path', { d: bars.map((bar, index) => `${index ? 'L' : 'M'}${x(index).toFixed(2)} ${y(bar.close).toFixed(2)}`).join(' '), fill: 'none', stroke: '#376b4b', 'stroke-width': 1.8, 'stroke-linejoin': 'round' }));
    }
    bars.forEach((bar, index) => {
      const colour = bar.close >= bar.open ? '#367050' : '#9d463b';
      if ($('#chart-mode').value === 'candles') {
        const group = node('g');
        group.append(node('title', {}, `${bar.date} ${bar.time}: open ${bar.open}, high ${bar.high}, low ${bar.low}, close ${bar.close}, volume ${bar.volume}`));
        group.append(node('line', { x1: x(index), x2: x(index), y1: y(bar.high), y2: y(bar.low), stroke: colour, 'stroke-width': 1 }));
        group.append(node('rect', { x: x(index) - candleWidth / 2, y: Math.min(y(bar.open), y(bar.close)), width: candleWidth, height: Math.max(1, Math.abs(y(bar.open) - y(bar.close))), fill: colour }));
        fragment.append(group);
      }
      fragment.append(node('rect', { x: x(index) - Math.max(.3, step * .28), y: height - 41 - bar.volume / maxVolume * 25, width: Math.max(.5, step * .56), height: bar.volume / maxVolume * 25, fill: colour, opacity: .3 }));
    });
    if (exitIndex !== null && bars[entryIndex] && bars[exitIndex]) {
      fragment.append(node('line', { x1: x(entryIndex), y1: y(bars[entryIndex].close), x2: x(exitIndex), y2: y(bars[exitIndex].close), stroke: '#94722f', 'stroke-width': 1.5, 'stroke-dasharray': '4 4' }));
      [entryIndex, exitIndex].forEach(index => fragment.append(node('circle', { cx: x(index), cy: y(bars[index].close), r: 4, fill: '#fffdf4', stroke: '#94722f', 'stroke-width': 1.5 })));
    }
    [0, Math.floor((bars.length - 1) / 2), bars.length - 1].forEach((index, position) => {
      fragment.append(node('text', { x: position === 0 ? left : position === 2 ? width - right : x(index), y: height - 15, fill: '#5f7051', 'font-family': 'monospace', 'font-size': 9, 'text-anchor': position === 0 ? 'start' : position === 2 ? 'end' : 'middle' }, bars[index].time));
    });
    svg.replaceChildren(fragment);
  }

  $('#entry').addEventListener('change', () => updateExit());
  $('#exit').addEventListener('change', updateComparison);
  $('#side').addEventListener('change', updateComparison);
  $('#chart-mode').addEventListener('change', draw);
  $('#apply-csv').addEventListener('click', () => apply($('#csv-input').value, 'Edited price data'));
  $('#restore-sample').addEventListener('click', () => apply(state.sample, 'EURUSD · 5-minute candles', true));
  $('#csv-file').addEventListener('change', async event => {
    const file = event.target.files[0];
    if (!file) return;
    if (file.size > 1_000_000) {
      $('#csv-status').classList.add('error');
      $('#csv-status').textContent = 'Use a CSV smaller than 1 MB for this preview.';
      return;
    }
    try { apply(await file.text(), file.name); }
    catch { $('#csv-status').textContent = 'The selected file could not be read.'; }
  });
  let resize;
  window.addEventListener('resize', () => { clearTimeout(resize); resize = setTimeout(draw, 100); });
  fetch(sampleUrl).then(response => { if (!response.ok) throw new Error('Sample unavailable'); return response.text(); }).then(text => {
    state.sample = text;
    apply(text, 'EURUSD · 5-minute candles', true);
  }).catch(() => {
    $('#csv-status').classList.add('error');
    $('#csv-status').textContent = 'The sample could not be loaded. Open the CSV editor to paste your own price rows.';
  });
})();
