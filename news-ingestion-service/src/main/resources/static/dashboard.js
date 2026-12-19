'use strict';

const REFRESH_MS = 15_000;
const SENTIMENTS = [['Negative', 'negative_count'], ['Neutral', 'neutral_count'], ['Positive', 'positive_count']];

const $ = id => document.getElementById(id);
const number = n => n.toLocaleString('en');
const dateTime = iso => new Date(iso).toLocaleString('en-GB', {dateStyle: 'medium', timeStyle: 'short'});
let shown = null;

// Text is always set with textContent, because source names come from configuration.
function element(tag, text, className) {
  const el = document.createElement(tag);
  if (text !== undefined) el.textContent = text;
  if (className) el.className = className;
  return el;
}

function percent(part, whole) {
  const value = part / whole * 100;
  return value < 1 ? '<1%' : Math.round(value) + '%';
}

function showTooltip(text, x, y) {
  const tip = $('tooltip');
  tip.textContent = text;
  tip.hidden = false;
  tip.style.left = Math.max(8, Math.min(x + 12, innerWidth - tip.offsetWidth - 8)) + 'px';
  tip.style.top = Math.max(8, y - tip.offsetHeight - 12) + 'px';
}

function hideTooltip() {
  $('tooltip').hidden = true;
}

function sentimentRow(name, counts) {
  const row = element('div', undefined, 'row');
  const bar = element('div', undefined, 'bar');
  const total = SENTIMENTS.reduce((sum, [, key]) => sum + counts[key], 0);
  for (const [label, key] of SENTIMENTS) {
    const count = counts[key];
    if (count === 0) continue;
    const share = percent(count, total);
    const text = `${number(count)} ${label.toLowerCase()} (${share})`;
    const part = element('div', undefined, label.toLowerCase());
    part.style.flexGrow = count;
    part.tabIndex = 0;
    part.setAttribute('role', 'img');
    part.setAttribute('aria-label', `${name}: ${text}`);
    part.append(element('span', share));
    part.addEventListener('pointermove', e => showTooltip(text, e.clientX, e.clientY));
    part.addEventListener('pointerleave', hideTooltip);
    part.addEventListener('focus', () => {
      const box = part.getBoundingClientRect();
      showTooltip(text, box.left, box.top);
    });
    part.addEventListener('blur', hideTooltip);
    bar.append(part);
  }
  if (total === 0) bar.append(element('p', 'No articles classified yet', 'muted'));
  row.append(element('div', name, 'name'), bar);
  return row;
}

function sourceRow(name, s) {
  const row = element('tr');
  const header = element('th', name);
  header.scope = 'row';
  row.append(header);
  for (const key of ['total_fetched', 'negative_count', 'neutral_count', 'positive_count',
    'total_indexed', 'index_failures', 'failed_requests', 'runs']) {
    row.append(element('td', number(s[key])));
  }
  row.append(element('td', dateTime(s.last_run)));
  return row;
}

function render(metrics) {
  const sources = Object.entries(metrics.sources);
  const hasRun = sources.length > 0;
  $('empty').hidden = hasRun;
  $('content').hidden = !hasRun;
  $('updated').textContent = hasRun ? 'Last run ' + dateTime(metrics.last_updated) : 'Waiting for the first run';
  if (!hasRun) return;

  const runs = sources.reduce((sum, [, s]) => sum + s.runs, 0);
  $('fetched').textContent = number(metrics.total_fetched);
  $('indexed').textContent = number(metrics.total_indexed);
  $('index-failures').textContent = number(metrics.index_failures);
  $('failed-requests').textContent = number(metrics.failed_requests);
  $('runs').textContent = `news API calls, in ${number(runs)} ${runs === 1 ? 'run' : 'runs'}`;
  $('sentiment').replaceChildren(sentimentRow('All sources', metrics),
      ...sources.map(([name, s]) => sentimentRow(name, s)));
  $('sources').replaceChildren(...sources.map(([name, s]) => sourceRow(name, s)));
}

async function refresh() {
  try {
    const response = await fetch('metrics', {signal: AbortSignal.timeout(10_000)});
    if (!response.ok) throw new Error('HTTP ' + response.status);
    const body = await response.text();
    if (body !== shown) {   // leave the page alone (focus, tooltip) when nothing changed
      hideTooltip();
      render(JSON.parse(body));
      shown = body;
    }
    $('problem').hidden = true;
  } catch (e) {
    $('problem').textContent = 'Cannot load metrics from the ingestion service. '
        + (shown ? 'The numbers below may be out of date. ' : '') + 'Trying again every 15 seconds.';
    $('problem').hidden = false;
    if (!shown) $('updated').textContent = '';
  }
  setTimeout(refresh, REFRESH_MS);
}

refresh();
