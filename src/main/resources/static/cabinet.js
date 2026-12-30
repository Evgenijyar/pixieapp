(() => {
  const BASE = location.pathname.replace(/\/(index\.html|login(\.html)?)?$/, '').replace(/\/+$/, '');
  const urlOf = (p) => (typeof p === 'string' && p.startsWith('/')) ? (BASE + p) : p;
  const qs = (id) => document.getElementById(id);
  const mainEl = qs('mainContent');
  const pageTitleEl = qs('pageTitle');
  const sbSalonName = qs('sbSalonName');
  const sbSalonSwitcher = qs('sbSalonSwitcher');
  const sbTariffCard = qs('sbTariffCard');
  const sbTariffMascot = qs('sbTariffMascot');
  const sbTariffName = qs('sbTariffName');
  const sbTariffSub = qs('sbTariffSub');
  const userBadge = qs('userBadge');
  const userAvatarDot = qs('userAvatarDot');
  const sidebarEl = qs('sidebar');
  const sbNavEl = qs('sbNav');
  const sbActivePill = qs('sbActivePill');
  const sbCollapseBtn = qs('sbCollapseBtn');
  const sbSalonMiniBtn = qs('sbSalonMiniBtn');
  const sbSalonMiniChar = qs('sbSalonMiniChar');
  const sbRailTooltip = qs('sbRailTooltip');
  const mainScrollEl = qs('mainScroll');
  const sbBackdrop = qs('sbBackdrop');
  const mobileMenuBtn = qs('mobileMenuBtn');
  const sbCloseBtn = qs('sbCloseBtn');
  const topNotifBtn = qs('topNotifBtn');
  const themeToggleBtn = qs('themeToggleBtn');
  const toastEl = qs('toast');

  const compModal = qs('compModal');
  const compModalTitle = qs('compModalTitle');
  const compSearchInput = qs('compSearchInput');
  const compSearchResults = qs('compSearchResults');
  const compRecommendedList = qs('compRecommendedList');

  const serviceRowModal = qs('serviceRowModal');
  const serviceRowModalTitle = qs('serviceRowModalTitle');
  const serviceRowPairs = qs('serviceRowPairs');
  const serviceRowSaveBtn = qs('serviceRowSaveBtn');

  const payModal = qs('payModal');
  const payModalTitle = qs('payModalTitle');
  const payModalSummary = qs('payModalSummary');
  const payModalOptions = qs('payModalOptions');
  const payModalNote = qs('payModalNote');
  const payConfirmBtn = qs('payConfirmBtn');

  const confirmModal = qs('confirmModal');
  const confirmModalTitle = qs('confirmModalTitle');
  const confirmModalBody = qs('confirmModalBody');
  const confirmCancelBtn = qs('confirmCancelBtn');
  const confirmOkBtn = qs('confirmOkBtn');

  const SUPPORT_TG_URL = 'https://t.me/lowanger';
  const SUPPORT_TG_HANDLE = '@lowanger';

  const SECTION_TITLES = {
    summary: 'Сводка',
    load: 'Загрузка салонов',
    reports: 'Отчёты',
    competitors: 'Конкуренты',
    pricing: 'Цены и услуги',
    team: 'Мастера',
    reviews: 'Отзывы',
    tariffs: 'Тариф и оплата',
    addons: 'Дополнительные опции',
    history: 'История операций',
    notifications: 'Уведомления',
    faq: 'Частые вопросы',
    videos: 'Видео-инструкции'
  };

  function getThemeChartPalette() {
    const cs = getComputedStyle(document.documentElement);
    const v = (name, fb) => (cs.getPropertyValue(name) || '').trim() || fb;
    return {
      target: v('--chart-target', '#1FC88E'),
      competitors: [
        v('--chart-1', '#6B5DF6'),
        v('--chart-2', '#F2B05E'),
        v('--chart-3', '#45B8E8'),
        v('--chart-4', '#B37FEB'),
        v('--chart-5', '#F2647D'),
        '#E07A5F',
        '#3D9970',
        '#9B72CF',
        '#E6A700',
        '#2B8A9E',
        '#D6689C',
        '#7A8B99'
      ],
      grid: v('--chart-grid', 'rgba(27, 25, 51, 0.09)'),
      surface: v('--surface', '#FFFFFF'),
      textMuted: v('--text-muted', '#666387')
    };
  }

  const ADDON_ICONS = {
    'building-plus': '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M3 21h18"/><path d="M5 21V7l8-4v18"/><path d="M19 21V11l-6-4"/><path d="M9 9h.01"/><path d="M9 13h.01"/><path d="M9 17h.01"/></svg>',
    'user-plus': '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M16 21v-2a4 4 0 0 0-4-4H5a4 4 0 0 0-4 4v2"/><circle cx="8.5" cy="7" r="4"/><line x1="20" y1="8" x2="20" y2="14"/><line x1="23" y1="11" x2="17" y2="11"/></svg>',
    hr: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M17 21v-2a4 4 0 0 0-4-4H5a4 4 0 0 0-4 4v2"/><circle cx="9" cy="7" r="4"/><path d="M23 21v-2a4 4 0 0 0-3-3.87"/><path d="M16 3.13a4 4 0 0 1 0 7.75"/></svg>',
    megaphone: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M3 11l18-5v12L3 13v-2z"/><path d="M11.6 16.8a3 3 0 1 1-5.8-1.6"/></svg>',
    scales: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M12 3v18"/><path d="M5 7h14"/><path d="M5 7l-2 7h4l-2-7z"/><path d="M19 7l-2 7h4l-2-7z"/><path d="M8 21h8"/></svg>',
    eye: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M1 12s4-8 11-8 11 8 11 8-4 8-11 8-11-8-11-8z"/><circle cx="12" cy="12" r="3"/></svg>',
    clock: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="10"/><polyline points="12 6 12 12 16 14"/></svg>',
    users: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M17 21v-2a4 4 0 0 0-4-4H5a4 4 0 0 0-4 4v2"/><circle cx="9" cy="7" r="4"/><path d="M23 21v-2a4 4 0 0 0-3-3.87"/><path d="M16 3.13a4 4 0 0 1 0 7.75"/></svg>',
    bell: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M18 8A6 6 0 0 0 6 8c0 7-3 9-3 9h18s-3-2-3-9"/><path d="M13.73 21a2 2 0 0 1-3.46 0"/></svg>',
    briefcase: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><rect x="2" y="7" width="20" height="14" rx="2"/><path d="M16 7V5a2 2 0 0 0-2-2h-4a2 2 0 0 0-2 2v2"/></svg>',
    map: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><polygon points="1 6 1 22 8 18 16 22 23 18 23 2 16 6 8 2 1 6"/><line x1="8" y1="2" x2="8" y2="18"/><line x1="16" y1="6" x2="16" y2="22"/></svg>',
    shield: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M12 22s8-4 8-10V5l-8-3-8 3v7c0 6 8 10 8 10z"/></svg>',
    search: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><circle cx="11" cy="11" r="8"/><line x1="21" y1="21" x2="16.65" y2="16.65"/></svg>',
    calendar: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><rect x="3" y="4" width="18" height="17" rx="2"/><line x1="16" y1="2" x2="16" y2="6"/><line x1="8" y1="2" x2="8" y2="6"/><line x1="3" y1="10" x2="21" y2="10"/></svg>',
    sparkles: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><polygon points="12 2 15.09 8.26 22 9.27 17 14.14 18.18 21.02 12 17.77 5.82 21.02 7 14.14 2 9.27 8.91 8.26 12 2"/></svg>',
    help: '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="10"/><path d="M9.09 9a3 3 0 0 1 5.83 1c0 2-3 3-3 3"/><line x1="12" y1="17" x2="12.01" y2="17"/></svg>'
  };

  let currentSection = 'summary';
  let currentWorkspace = null;
  let lastSummaryData = null;
  let lastCompetitorsData = null;
  let lastPricingData = null;
  let lastRemovedCompetitor = null;
  let compModalMode = 'add';
  let compReplaceOldId = null;
  let pendingPayAction = null;
  let pendingConfirmAction = null;
  let toastTimer = null;

  // Sub-tab & filter states
  let pricingSubTab = 'compare';   // compare | popular | shifts
  let priceShiftsFilter = 'all';   // 'all' | String(companyId)
  let teamSubTab = 'masters';      // masters | compMasters | hr
  let compMastersFilter = 'all';   // 'all' | String(companyId)
  let hrEventsFilter = 'all';      // 'all' | String(companyId)
  let reviewsSubTab = 'own';       // own | competitors
  let ownReviewsFilter = 'all';    // all | unanswered | low
  let compReviewsFilter = 'all';   // all | low

  // Instant client-side cache for fast tab switching
  const clientCache = new Map();
  const clearClientCache = () => clientCache.clear();

  function showToast(msg) {
    toastEl.textContent = msg;
    toastEl.hidden = false;
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => { toastEl.hidden = true; }, 3400);
  }

  function esc(s) {
    return String(s ?? '').replace(/[&<>"']/g, m => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[m]));
  }

  function rub(n) {
    if (n == null || Number.isNaN(Number(n))) return '—';
    return Math.round(Number(n)).toLocaleString('ru-RU') + ' ₽';
  }

  function addonIconHtml(key) {
    return `<span class="addon-ico-wrap" aria-hidden="true">${ADDON_ICONS[key] || ADDON_ICONS.sparkles}</span>`;
  }

  function pluralRu(n, one, few, many) {
    const a = Math.abs(n) % 100;
    const m = a % 10;
    if (a >= 11 && a <= 14) return many;
    if (m === 1) return one;
    if (m >= 2 && m <= 4) return few;
    return many;
  }

  async function api(url, opts = {}) {
    const isGet = !opts.method || opts.method.toUpperCase() === 'GET';
    if (isGet && !opts.noCache && clientCache.has(url)) {
      return clientCache.get(url);
    }
    const res = await fetch(urlOf(url), {
      headers: { 'Content-Type': 'application/json', ...(opts.headers || {}) },
      ...opts
    });
    if (res.status === 401) {
      window.location.href = urlOf('/login');
      throw new Error('Требуется вход');
    }
    const text = await res.text();
    let data = null;
    try { data = text ? JSON.parse(text) : {}; } catch (_) { data = { error: text }; }
    if (!res.ok) throw new Error((data && data.error) || ('Ошибка HTTP ' + res.status));
    if (isGet && !opts.noCache) {
      clientCache.set(url, data);
    }
    return data;
  }

  function prefetchSections() {
    const urls = [
      '/api/cabinet/load',
      '/api/cabinet/competitors',
      '/api/cabinet/pricing',
      '/api/cabinet/team-reviews?unansweredOnly=false',
      '/api/cabinet/billing',
      '/api/cabinet/notifications',
      '/api/cabinet/reports',
      '/api/cabinet/faq'
    ];
    let idx = 0;
    const step = () => {
      if (idx >= urls.length) return;
      const u = urls[idx++];
      if (clientCache.has(u)) { step(); return; }
      api(u).catch(() => {}).finally(() => setTimeout(step, 80));
    };
    setTimeout(step, 250);
  }

  function updateSidebarWorkspace(ws) {
    if (!ws) return;
    currentWorkspace = ws;
    const sName = ws.name || 'Салон';
    sbSalonName.textContent = sName;
    if (sbSalonMiniChar) sbSalonMiniChar.textContent = (sName.trim()[0] || 'П').toUpperCase();
    if (sbSalonMiniBtn) sbSalonMiniBtn.dataset.railTip = 'Салон: ' + sName;
    sbTariffMascot.src = urlOf(ws.mascotAsset || '/assets/pixie/pixie_tier2_assistant.png');
    sbTariffName.textContent = `Тариф «${ws.tariffName}»`;
    const cap = ws.planCapabilities;
    const lim = ws.competitorsLimit || 0;
    const limWord = pluralRu(lim, 'конкурента', 'конкурентов', 'конкурентов');
    sbTariffSub.textContent = cap
      ? `${cap.isLiveDaily ? 'Ежедневно' : cap.cadenceLabel} · до ${lim} ${limWord}`
      : `До ${lim} ${limWord} · до ${ws.paidUntil}`;
  }

  function renderFreshnessBar(cap) {
    if (!cap) return '';
    if (cap.isLiveDaily) {
      return `<div style="display:flex; align-items:center; gap:8px; flex-wrap:wrap; margin-top:8px; font-size:12px;">
        <span class="badge ok">Данные обновляются каждый день</span>
        <span class="muted">История ${cap.historyDays} дн. · прогноз ${cap.forecastDays} дн.</span>
      </div>`;
    }
    return `<div style="display:flex; align-items:center; gap:8px; flex-wrap:wrap; margin-top:8px; font-size:12px;">
      <span class="badge warn">Данные на ${esc(cap.snapshotDateLabel)} · следующее обновление ${esc(cap.nextUpdateDateLabel)}</span>
      <span class="muted">${esc(cap.cadenceLabel)}</span>
      <button type="button" class="sm" onclick="window.__nav('tariffs')">Нужно чаще? →</button>
    </div>`;
  }

  function bookingShortChip(c) {
    const ya = Boolean(c.bookingYandex);
    const g2 = Boolean(c.booking2gis);
    if (ya && g2) return '<span class="badge ok">Яндекс ✓ · 2ГИС ✓</span>';
    if (ya) return '<span class="badge warn">только Яндекс</span>';
    if (g2) return '<span class="badge warn">только 2ГИС</span>';
    return '<span class="badge neutral">нет на картах</span>';
  }

  // --- Smooth Cubic Bezier Curve Generator (Catmull-Rom -> Cubic Bezier) ---
  function buildSmoothPath(pts, minY, maxY) {
    if (!pts || !pts.length) return '';
    if (pts.length === 1) return `M${pts[0].x.toFixed(1)},${pts[0].y.toFixed(1)}`;
    const clampY = (y) => Math.max(minY, Math.min(maxY, y));
    let d = `M${pts[0].x.toFixed(1)},${pts[0].y.toFixed(1)}`;
    for (let i = 0; i < pts.length - 1; i++) {
      const p0 = pts[i > 0 ? i - 1 : i];
      const p1 = pts[i];
      const p2 = pts[i + 1];
      const p3 = pts[i + 2 < pts.length ? i + 2 : i + 1];
      const cp1x = p1.x + (p2.x - p0.x) / 6;
      const cp1y = clampY(p1.y + (p2.y - p0.y) / 6);
      const cp2x = p2.x - (p3.x - p1.x) / 6;
      const cp2y = clampY(p2.y - (p3.y - p1.y) / 6);
      d += ` C${cp1x.toFixed(1)},${cp1y.toFixed(1)} ${cp2x.toFixed(1)},${cp2y.toFixed(1)} ${p2.x.toFixed(1)},${p2.y.toFixed(1)}`;
    }
    return d;
  }

  // --- Smooth KPI Numeric Count-Up (600ms easeOut, respects reduced-motion) ---
  const prefersReducedMotion = () => window.matchMedia && window.matchMedia('(prefers-reduced-motion: reduce)').matches;
  function animateKpiNumbers(container) {
    if (!container || prefersReducedMotion()) return;
    container.querySelectorAll('[data-countup]').forEach(el => {
      const target = Number(el.dataset.countup);
      if (Number.isNaN(target)) return;
      const prefix = el.dataset.prefix || '';
      const suffix = el.dataset.suffix || '';
      const duration = 560;
      const start = performance.now();
      const tick = (now) => {
        const p = Math.min(1, (now - start) / duration);
        const eased = 1 - Math.pow(1 - p, 3);
        const cur = Math.round(target * eased);
        const sign = cur > 0 && prefix === '+' ? '+' : (cur === 0 && prefix === '+' ? '' : prefix);
        el.textContent = `${sign}${cur}${suffix}`;
        if (p < 1) requestAnimationFrame(tick);
      };
      requestAnimationFrame(tick);
    });
  }

  // --- Mint Smooth Sparkline inside Signature Dark-Indigo "Laptop" Card ---
  function renderLaptopSparklineSvg(series) {
    if (!Array.isArray(series) || !series.length) return '';
    const target = series.find(s => s.isTarget) || series[0];
    const rawPts = (target.days || []).map((d, i) => ({
      i,
      pct: (d.dayOff || d.loadPct == null) ? null : Math.max(0, Math.min(100, d.loadPct))
    }));
    const valid = rawPts.filter(p => p.pct != null);
    if (valid.length < 2) return '';

    const W = 280, H = 56, padX = 4, padY = 6;
    const xAt = (i) => padX + (rawPts.length > 1 ? (i * (W - padX * 2)) / (rawPts.length - 1) : (W - padX * 2) / 2);
    const yAt = (pct) => padY + (H - padY * 2) - (pct / 100) * (H - padY * 2);

    const coords = valid.map(p => ({ x: xAt(p.i), y: yAt(p.pct) }));
    const lineD = buildSmoothPath(coords, padY, H - padY);
    const first = coords[0];
    const last = coords[coords.length - 1];
    const areaD = `${lineD} L${last.x.toFixed(1)},${H} L${first.x.toFixed(1)},${H} Z`;

    return `<svg class="laptop-kpi-spark" viewBox="0 0 ${W} ${H}" preserveAspectRatio="none" aria-hidden="true">
      <defs>
        <linearGradient id="pixieLaptopSparkFill" x1="0" y1="0" x2="0" y2="1">
          <stop offset="0%" stop-color="#2CE5A7" stop-opacity="0.38"/>
          <stop offset="100%" stop-color="#2CE5A7" stop-opacity="0.01"/>
        </linearGradient>
      </defs>
      <path d="${areaD}" fill="url(#pixieLaptopSparkFill)"/>
      <path class="chart-path-draw" d="${lineD}" fill="none" stroke="#2CE5A7" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round"/>
    </svg>`;
  }

  // --- SVG Load Area/Line Chart (Smooth Cubic Curves + Mint Gradient + Animated Tooltip) ---
  function renderLoadChartSvg(series) {
    if (!Array.isArray(series) || !series.length) {
      return '<div class="muted">Недостаточно данных для графика загрузки.</div>';
    }
    const pal = getThemeChartPalette();
    const days = series[0].days || [];
    const W = Math.max(680, days.length * 76), H = 258, padL = 44, padR = 32, padT = 18, padB = 34;
    const plotW = W - padL - padR;
    const plotH = H - padT - padB;
    const xAt = (i) => padL + (days.length > 1 ? (i * plotW) / (days.length - 1) : plotW / 2);
    const yAt = (pct) => padT + plotH - (Math.max(0, Math.min(100, pct)) / 100) * plotH;

    let grid = '';
    for (const v of [0, 25, 50, 75, 100]) {
      const y = yAt(v);
      grid += `<line x1="${padL}" y1="${y}" x2="${W - padR}" y2="${y}" stroke="${pal.grid}" stroke-dasharray="3 4"/>`;
      grid += `<text x="${padL - 9}" y="${y + 4}" text-anchor="end" fill="${pal.textMuted}" font-size="11" style="font-variant-numeric:tabular-nums;">${v}%</text>`;
    }
    let xLabels = '';
    days.forEach((d, i) => {
      xLabels += `<text x="${xAt(i)}" y="${H - 10}" text-anchor="middle" fill="${pal.textMuted}" font-size="11" style="font-variant-numeric:tabular-nums;">${esc(d.dateLabel)}</text>`;
    });

    const colorMap = new Map();
    let compIdx = 0;
    series.forEach((s) => {
      if (s.isTarget) {
        colorMap.set(s.companyId, pal.target);
      } else {
        colorMap.set(s.companyId, pal.competitors[compIdx % pal.competitors.length]);
        compIdx++;
      }
    });

    let legend = '';
    series.forEach((s) => {
      const color = colorMap.get(s.companyId);
      legend += `<span class="chart-legend-item"><span class="legend-dot" style="background:${color}; ${s.isTarget ? 'width:11px;height:11px;' : 'opacity:0.82;'}"></span>${s.isTarget ? '<strong>Вы: ' + esc(s.name) + '</strong>' : esc(s.name)}</span>`;
    });

    const ordered = [...series].sort((a, b) => (a.isTarget ? 1 : 0) - (b.isTarget ? 1 : 0));
    const defs = `<defs>
      <linearGradient id="pixieTargetAreaGrad" x1="0" y1="0" x2="0" y2="1">
        <stop offset="0%" stop-color="${pal.target}" stop-opacity="0.34"/>
        <stop offset="100%" stop-color="${pal.target}" stop-opacity="0.0"/>
      </linearGradient>
    </defs>`;

    let paths = '';
    ordered.forEach((s) => {
      const color = colorMap.get(s.companyId);
      const sw = s.isTarget ? 3.4 : 1.85;
      const op = s.isTarget ? 1 : 0.72;
      let lineSegments = '';
      let areaSegments = '';
      let segPts = [];
      let dots = '';

      const flushSegment = () => {
        if (segPts.length >= 2) {
          const smooth = buildSmoothPath(segPts, padT, padT + plotH);
          lineSegments += smooth + ' ';
          if (s.isTarget) {
            const baseY = (padT + plotH).toFixed(1);
            const first = segPts[0];
            const last = segPts[segPts.length - 1];
            areaSegments += `<path d="${smooth} L${last.x.toFixed(1)},${baseY} L${first.x.toFixed(1)},${baseY} Z" fill="url(#pixieTargetAreaGrad)"/>`;
          }
        }
        segPts = [];
      };

      (s.days || []).forEach((pt, i) => {
        if (pt.dayOff || pt.loadPct == null) {
          flushSegment();
          return;
        }
        const x = xAt(i), y = yAt(pt.loadPct);
        segPts.push({ x, y });
        dots += `<circle class="chart-dot" tabindex="0" cx="${x.toFixed(1)}" cy="${y.toFixed(1)}" r="${s.isTarget ? 5 : 3.2}" fill="${color}" fill-opacity="${op}" stroke="${pal.surface}" stroke-width="${s.isTarget ? 2 : 1.2}" data-tt-salon="${esc(s.isTarget ? 'Вы: ' + s.name : s.name)}" data-tt-date="${esc(pt.dateLabel)}" data-tt-val="${esc(pt.label)}"></circle>`;
      });
      flushSegment();

      if (areaSegments) paths += areaSegments;
      if (lineSegments.trim()) {
        paths += `<path class="chart-path-draw" d="${lineSegments.trim()}" fill="none" stroke="${color}" stroke-width="${sw}" stroke-linecap="round" stroke-linejoin="round" opacity="${op}"/>`;
      }
      paths += dots;
    });

    return `<div class="chart-legend">${legend}</div>
      <div class="chart-wrap">
        <div class="chart-box">
          <svg viewBox="0 0 ${W} ${H}" style="width:100%; height:auto; display:block;">${defs}${grid}${xLabels}${paths}</svg>
        </div>
        <div class="chart-tooltip" role="tooltip" aria-hidden="true"></div>
      </div>`;
  }

  function bindChartTooltips(container) {
    const wrap = container.querySelector('.chart-wrap');
    if (!wrap) return;
    const tip = wrap.querySelector('.chart-tooltip');
    if (!tip) return;

    const showFor = (dot) => {
      const wrapRect = wrap.getBoundingClientRect();
      const dotRect = dot.getBoundingClientRect();
      const cx = dotRect.left + dotRect.width / 2 - wrapRect.left;
      const cy = dotRect.top - wrapRect.top;
      tip.innerHTML = `<strong>${esc(dot.dataset.ttSalon)}</strong><br>${esc(dot.dataset.ttDate)} · ${esc(dot.dataset.ttVal)}`;
      tip.classList.add('visible');
      tip.setAttribute('aria-hidden', 'false');
      const halfW = (tip.offsetWidth || 160) / 2;
      const minX = halfW + 8;
      const maxX = Math.max(minX, wrapRect.width - halfW - 8);
      const clampedX = Math.max(minX, Math.min(maxX, cx));
      tip.style.left = clampedX + 'px';
      tip.style.top = Math.max(48, cy) + 'px';
    };
    const hide = () => {
      tip.classList.remove('visible');
      tip.setAttribute('aria-hidden', 'true');
    };

    wrap.querySelectorAll('.chart-dot').forEach(dot => {
      dot.addEventListener('mouseenter', () => showFor(dot));
      dot.addEventListener('focus', () => showFor(dot));
      dot.addEventListener('mouseleave', hide);
      dot.addEventListener('blur', hide);
    });
  }

  // =========================================================================
  // 1. Сводка ("Indigo, Periwinkle & Mint AI" Bento Grid)
  // =========================================================================
  async function renderSummary() {
    const d = await api('/api/cabinet/summary');
    lastSummaryData = d;
    updateSidebarWorkspace(d.workspace);
    const k = d.kpis || {};
    const cap = (d.workspace && d.workspace.planCapabilities) || {};
    const fDays = cap.forecastDays || 7;
    const revGap = k.reviewsGap || {};
    const events = d.recentEvents || [];
    const actions = Array.isArray(d.pixieActions) ? d.pixieActions : [];
    const compNames = Array.isArray(d.competitorNames) ? d.competitorNames : [];
    const compCnt = k.trackedCompetitorsCount || compNames.length || 0;

    const priceValHtml = k.priceDiffPct != null
      ? (k.priceDiffPct === 0
          ? 'На уровне рынка'
          : `<span data-countup="${k.priceDiffPct}" data-prefix="${k.priceDiffPct > 0 ? '+' : ''}" data-suffix="% к рынку">${k.priceDiffPct > 0 ? '+' : ''}${k.priceDiffPct}% к рынку</span>`)
      : esc(k.priceLevel || 'Средний');

    const loadValAttr = k.myNextLoad7d != null
      ? `data-countup="${k.myNextLoad7d}" data-suffix="%"`
      : '';

    mainEl.innerHTML = `
      <section class="bento-hero-grid">
        <div class="pixie-hero">
          <img src="${esc(urlOf(d.workspace.mascotAsset))}" alt="Пикси">
          <div style="flex:1; min-width:0;">
            <div style="display:flex; align-items:center; justify-content:space-between; gap:10px; flex-wrap:wrap; margin-bottom:4px;">
              <div class="pixie-hero-title" style="margin:0;">Главное сейчас · Тариф «${esc(d.workspace.tariffName)}»</div>
              <a class="btn-link primary sm" href="${esc(urlOf('/api/cabinet/reports/latest/pdf'))}" target="_blank">Скачать PDF-отчёт</a>
            </div>
            <div class="pixie-hero-text">${esc(d.pixieSummary)}</div>
            ${actions.length ? `
              <div style="margin-top:10px; font-size:11px; font-weight:700; color:var(--text-muted); text-transform:uppercase; letter-spacing:0.06em;">Что это значит</div>
              <ul class="pixie-actions-list">${actions.map(a => `<li>${esc(a)}</li>`).join('')}</ul>
            ` : ''}
            ${renderFreshnessBar(cap)}
          </div>
        </div>

        <div class="laptop-kpi-card" role="button" tabindex="0" onclick="window.__nav('load')" onkeydown="if(event.key==='Enter'||event.key===' '){event.preventDefault();window.__nav('load');}">
          <div>
            <div class="laptop-kpi-head">
              <div class="laptop-kpi-label">Загрузка на ${fDays} дн.</div>
              <span class="laptop-kpi-pill">
                <span class="mint-dot-wrap" aria-hidden="true"><span class="mint-dot-ring"></span><span class="mint-dot-core"></span></span>
                Прогноз
              </span>
            </div>
            <div class="laptop-kpi-val" ${loadValAttr}>${k.myNextLoad7d != null ? k.myNextLoad7d + '%' : '—'}</div>
          </div>
          <div class="laptop-kpi-sub">
            У ${compCnt} конкурентов в среднем: <strong>${k.compNextLoad7d != null ? k.compNextLoad7d + '%' : '—'}</strong><br>
            Завтра: ${esc(k.myTomorrow || '—')}
          </div>
          ${renderLaptopSparklineSvg(d.loadChartSeries)}
        </div>
      </section>

      <section class="kpi-row-3">
        <div class="kpi-card clickable" onclick="window.__nav('pricing')">
          <div class="kpi-label">Цены vs конкуренты</div>
          <div class="kpi-val">${priceValHtml}</div>
          <div class="kpi-sub">${esc(k.priceLevelNote || '')}</div>
        </div>
        <div class="kpi-card clickable" onclick="window.__nav('reviews')">
          <div class="kpi-label">Рейтинги и отзывы</div>
          <div class="kpi-val">Я ${k.yandexRating ?? '—'}★ · 2ГИС ${k.twoGisRating ?? '—'}★</div>
          <div class="kpi-sub">${k.unansweredReviewsCount > 0 ? `Без ответа: <strong>${k.unansweredReviewsCount}</strong> · ` : ''}Яндекс: ${k.yandexReviews ?? 0} (${esc(revGap.yandex || '—')})</div>
        </div>
        <div class="kpi-card clickable" onclick="window.__nav('team')">
          <div class="kpi-label">Карточка и мастера</div>
          <div class="kpi-val" style="font-size:16px; line-height:1.35; margin-top:4px;">${esc(k.bookingHuman || '—')}</div>
          <div class="kpi-sub">Без фото: ${k.mastersWithoutPhoto ?? 0} · Без свободных окон 3+ дн.: ${k.mastersZeroSlots3d ?? 0}</div>
        </div>
      </section>

      <section class="bento-main-grid">
        <div class="card">
          <div class="card-head">
            <div>
              <h2>Прогноз загрузки на ${fDays} дн. вперёд</h2>
              <div class="muted" style="font-size:12.5px; margin-top:2px;">
                Сравнение с ${compCnt} ${pluralRu(compCnt, 'салоном', 'салонами', 'салонами')} рядом ·
                <button type="button" class="text-link" onclick="window.__nav('competitors')">Изменить список</button>
              </div>
            </div>
            <button type="button" class="sm" onclick="window.__nav('load')">Открыть таблицу →</button>
          </div>
          <div id="summaryChartHost">${renderLoadChartSvg(d.loadChartSeries)}</div>
          ${d.chartDayHint ? `<div class="insight-footer">${esc(d.chartDayHint)}</div>` : ''}
        </div>

        <div class="card">
          <div class="card-head">
            <h2>События у конкурентов</h2>
            <div style="display:flex; gap:6px; align-items:center;">
              <span class="badge warn">Цены</span>
              <span class="badge ok">Мастера</span>
            </div>
          </div>
          <div class="feed-list">
            ${events.length ? events.map(ev => `
              <div class="feed-item">
                <div style="display:flex; justify-content:space-between; gap:8px; margin-bottom:4px; align-items:center; flex-wrap:wrap;">
                  <strong>${esc(ev.salon)}</strong>
                  <span class="badge ${ev.type === 'PRICE' ? 'warn' : 'ok'}">${ev.type === 'PRICE' ? 'Цены' : 'Мастера'} · ${esc(ev.date)}</span>
                </div>
                <div class="muted" style="font-size:12.5px;">${esc(ev.text)}</div>
              </div>
            `).join('') : '<div class="muted">За последнее время заметных изменений цен и состава мастеров у отслеживаемых конкурентов не зафиксировано.</div>'}
          </div>
        </div>
      </section>
    `;

    bindChartTooltips(mainEl);
    animateKpiNumbers(mainEl);
  }

  // =========================================================================
  // 2. Загрузка салонов (инвертированная цветовая шкала: зелёный = высокая)
  // =========================================================================
  async function renderLoad() {
    const d = await api('/api/cabinet/load');
    const matrix = d.matrix || [];
    const days = matrix.length ? (matrix[0].days || []) : [];
    const opps = d.opportunities || [];
    const cap = d.planCapabilities || {};
    const fDays = cap.forecastDays || days.length || 7;
    const pastLabel = d.pastPeriodLabel || 'Средняя за прошлую неделю';

    const cellHtml = (pt) => {
      if (pt.dayOff) return '<div class="hm-cell hm-off" title="У мастеров нет открытой смены в этот день">Выходной<span class="hm-sub">нет смены</span></div>';
      if (pt.fullyBooked) return '<div class="hm-cell hm-high" title="Все окна заняты">100%<span class="hm-sub">мест нет</span></div>';
      const cls = pt.loadPct >= 75 ? 'hm-high' : (pt.loadPct >= 40 ? 'hm-mid' : 'hm-low');
      return `<div class="hm-cell ${cls}">${pt.loadPct}%<span class="hm-sub">${pt.freeSlots} своб.</span></div>`;
    };

    mainEl.innerHTML = `
      ${opps.length ? `
        <div class="card" style="border-color:var(--accent-border);">
          <div class="card-head no-divider"><h3>Где сейчас есть окно спроса</h3></div>
          <div class="stack-sm">${opps.map(o => `<div class="alert-info">${esc(o)}</div>`).join('')}</div>
        </div>` : ''}

      <div class="card">
        <div class="card-head">
          <div>
            <h2>Прогноз загрузки на ${fDays} дн. вперёд</h2>
            ${renderFreshnessBar(cap)}
          </div>
          <span class="muted" style="font-size:12.5px;">Верхняя строка — ваш салон</span>
        </div>

        <div class="hm-legend">
          <span class="hm-legend-item"><span class="hm-swatch hm-high"></span> 75–100% — высокая загрузка</span>
          <span class="hm-legend-item"><span class="hm-swatch hm-mid"></span> 40–74% — средняя</span>
          <span class="hm-legend-item"><span class="hm-swatch hm-low"></span> 0–39% — мало записей</span>
          <span class="hm-legend-item"><span class="hm-swatch hm-off"></span> Выходной (нет смены)</span>
        </div>

        <div class="table-wrap">
          <table class="load-table">
            <thead>
              <tr>
                <th>Салон</th>
                <th class="num col-past-avg" title="Фактическая средняя загрузка за прошедший период">${esc(pastLabel)}</th>
                ${days.map(x => `<th style="text-align:center;">${esc(x.dateLabel)}</th>`).join('')}
              </tr>
            </thead>
            <tbody>
              ${matrix.map(r => `
                <tr class="${r.isTarget ? 'target-row' : ''}">
                  <td style="white-space:nowrap;">${r.isTarget ? '<span class="badge">Вы</span> ' : ''}${esc(r.name)}</td>
                  <td class="num col-past-avg">${r.past7dLoadPct != null ? r.past7dLoadPct + '%' : '—'}</td>
                  ${(r.days || []).map(pt => `<td>${cellHtml(pt)}</td>`).join('')}
                </tr>
              `).join('')}
            </tbody>
          </table>
        </div>

        <div class="insight-footer">
          <strong>Как читать таблицу:</strong> 0% — все окна свободны, 100% — свободных окон нет. ${esc(d.methodologyNote || '')}
        </div>
      </div>
    `;
  }

  // =========================================================================
  // 3. Конкуренты (исправлены мастера, короткие чипы, удаление с подтверждением и отменой)
  // =========================================================================
  async function renderCompetitors() {
    const d = await api('/api/cabinet/competitors');
    lastCompetitorsData = d;
    const comps = d.competitors || [];

    const ratingCell = (c) => {
      const ya = c.yandexRating != null ? `Я ${c.yandexRating}★` : 'Я — нет рейтинга';
      const g2 = c.twoGisRating != null ? `2ГИС ${c.twoGisRating}★` : '2ГИС — нет рейтинга';
      return `${ya}<div class="muted" style="font-size:11.5px;">${g2}</div>`;
    };

    mainEl.innerHTML = `
      ${lastRemovedCompetitor ? `
        <div class="alert-info" style="display:flex; align-items:center; justify-content:space-between; gap:10px; flex-wrap:wrap;">
          <span>Салон <strong>«${esc(lastRemovedCompetitor.name)}»</strong> убран из наблюдения.</span>
          <button type="button" class="sm primary" id="btnUndoRemoveComp">Вернуть в список</button>
        </div>` : ''}

      <div class="card">
        <div class="card-head">
          <div>
            <h2>Отслеживаемые салоны рядом (${d.used} из ${d.limit})</h2>
            <div class="muted" style="font-size:12.5px; margin-top:2px;">Можно заменить любой салон или добавить ещё одного конкурента в наблюдение.</div>
          </div>
          <div style="display:flex; gap:8px; flex-wrap:wrap;">
            ${d.canAddMore
              ? `<button type="button" class="primary" id="btnAddComp">+ Добавить конкурента</button>`
              : `<button type="button" class="primary" id="btnBuyExtraSlot">+1 слот конкурента</button>`}
          </div>
        </div>
        <div class="table-wrap">
          <table>
            <thead>
              <tr>
                <th>Салон</th>
                <th>Расстояние</th>
                <th class="num">Загрузка</th>
                <th>Рейтинг на картах</th>
                <th class="num">Новые отзывы (90 дн.)</th>
                <th class="num">Мастера</th>
                <th>Онлайн-запись</th>
                <th style="text-align:right;">Действия</th>
              </tr>
            </thead>
            <tbody>
              ${comps.length ? comps.map(c => `
                <tr>
                  <td>
                    <strong>${esc(c.name)}</strong>
                    <div class="muted" style="font-size:11.5px;">${esc(c.address || '—')}</div>
                  </td>
                  <td style="white-space:nowrap;">${esc(c.distanceHuman || '—')}</td>
                  <td class="num">${c.past7dLoadPct != null ? c.past7dLoadPct + '%' : '—'}</td>
                  <td style="white-space:nowrap;">${ratingCell(c)}</td>
                  <td class="num">${c.reviews90d ?? 0}</td>
                  <td class="num">${c.mastersCount ?? c.activeMasters ?? 0}</td>
                  <td>${bookingShortChip(c)}</td>
                  <td style="text-align:right; white-space:nowrap;">
                    <button type="button" class="sm" data-replace-id="${c.companyId}" data-replace-name="${esc(c.name)}">Заменить</button>
                    <button type="button" class="sm subtle-danger" data-remove-id="${c.companyId}" data-remove-name="${esc(c.name)}">Убрать</button>
                  </td>
                </tr>
              `).join('') : '<tr><td colspan="8" class="muted">Список конкурентов пуст. Нажмите «+ Добавить конкурента».</td></tr>'}
            </tbody>
          </table>
        </div>
        ${d.summaryConclusion ? `<div class="insight-footer">${esc(d.summaryConclusion)}</div>` : ''}
      </div>
    `;

    qs('btnUndoRemoveComp')?.addEventListener('click', async () => {
      if (!lastRemovedCompetitor) return;
      try {
        await api('/api/cabinet/competitors', {
          method: 'POST',
          body: JSON.stringify({ companyId: lastRemovedCompetitor.id })
        });
        showToast(`Салон «${lastRemovedCompetitor.name}» возвращён в список`);
        lastRemovedCompetitor = null;
        clearClientCache();
        await renderCompetitors();
      } catch (e) { showToast(e.message); }
    });

    qs('btnAddComp')?.addEventListener('click', () => openCompModal('add', null, 'Добавить конкурента'));

    qs('btnBuyExtraSlot')?.addEventListener('click', () => {
      openPayModal({
        title: 'Подключить +1 слот конкурента',
        summaryHtml: '<strong>Опция «+1 конкурент в наблюдение» — 170 ₽ / месяц</strong><br>Добавляет ещё один салон сверх лимита тарифа без смены плана. Сразу после подключения можно выбрать новый салон.',
        noteText: 'Доплата списывается раз в месяц вместе с подпиской. Отключить можно в любой момент.',
        confirmLabel: 'Подключить',
        onConfirm: async () => {
          await api('/api/cabinet/billing/addon', { method: 'POST', body: JSON.stringify({ addonCode: 'extra_competitor' }) });
          clearClientCache();
          showToast('Добавлен +1 слот конкурента!');
          await renderCompetitors();
        }
      });
    });

    mainEl.querySelectorAll('[data-replace-id]').forEach(b => {
      b.addEventListener('click', () => openCompModal('replace', Number(b.dataset.replaceId), `Заменить «${b.dataset.replaceName}»`));
    });

    mainEl.querySelectorAll('[data-remove-id]').forEach(b => {
      b.addEventListener('click', () => {
        const cid = Number(b.dataset.removeId);
        const cname = b.dataset.removeName || 'салон';
        openConfirmModal({
          title: 'Убрать конкурента из наблюдения?',
          bodyHtml: `<p style="margin:0;">Салон <strong>«${esc(cname)}»</strong> перестанет участвовать в сравнении цен, загрузки и в регулярных отчётах. Вы сможете вернуть его или выбрать другой салон в любой момент.</p>`,
          okLabel: 'Убрать',
          okClass: 'danger',
          onOk: async () => {
            await api(`/api/cabinet/competitors/${cid}`, { method: 'DELETE' });
            lastRemovedCompetitor = { id: cid, name: cname };
            clearClientCache();
            showToast('Конкурент убран из наблюдения');
            await renderCompetitors();
          }
        });
      });
    });
  }

  function openCompModal(mode, oldId, title) {
    compModalMode = mode;
    compReplaceOldId = oldId;
    compModalTitle.textContent = title;
    compSearchInput.value = '';
    compSearchResults.innerHTML = '';
    const rec = (lastCompetitorsData && lastCompetitorsData.recommended) || [];
    compRecommendedList.innerHTML = rec.map(c => renderCompOptionRow(c)).join('');
    compModal.showModal();
  }

  function renderCompOptionRow(c) {
    return `<div class="feed-item" style="display:flex; align-items:center; justify-content:space-between; gap:10px;">
      <div>
        <strong>${esc(c.name)}</strong>
        <div class="muted" style="font-size:12px;">${esc(c.address || '—')}${c.distanceHuman && c.distanceHuman !== '—' ? ' · ' + esc(c.distanceHuman) : ''}</div>
      </div>
      ${c.alreadyTracked
        ? '<span class="badge ok">В списке</span>'
        : `<button type="button" class="sm primary" data-pick-comp="${c.companyId}">Выбрать</button>`}
    </div>`;
  }

  // =========================================================================
  // 4. Цены и услуги (3 вкладки — локальное обновление без перерисовки страницы)
  // =========================================================================
  function renderPriceShiftsList(shifts, shiftDays, animate = false) {
    const host = qs('priceShiftsListHost');
    if (!host) return;
    const filtered = priceShiftsFilter === 'all'
      ? shifts
      : shifts.filter(s => String(s.companyId) === priceShiftsFilter);

    host.innerHTML = filtered.length ? filtered.map(s => `
      <div class="feed-item">
        <div style="display:flex; justify-content:space-between; gap:8px; align-items:center; flex-wrap:wrap;">
          <strong>${esc(s.salonName)}</strong>
          <span class="badge ${s.diffPct > 0 ? 'ok' : 'bad'}">${s.diffPct > 0 ? '+' : ''}${s.diffPct}% · ${esc(s.date)}</span>
        </div>
        <div class="muted" style="font-size:12.5px;">${esc(s.serviceTitle)}: ${rub(s.oldPrice)} → <strong>${rub(s.newPrice)}</strong></div>
      </div>
    `).join('') : `<div class="muted">За последние ${shiftDays} дней заметных изменений прайса у конкурентов не зафиксировано.</div>`;
    if (animate) triggerPanelAnimation(host);
  }

  function renderPricingTabBody(d, animate = false) {
    const body = qs('pricingTabBody');
    if (!body || !d) return;
    const rows = d.comparisons || [];
    const miss = d.missingServices || [];
    const shifts = d.priceShifts30d || [];
    const comps = d.competitors || [];
    const topDiv = d.topDivergences || [];
    const shiftDays = d.priceShiftDays || 30;

    if (pricingSubTab === 'popular') {
      body.innerHTML = `
        <div class="muted" style="font-size:13px; margin-bottom:10px;">Услуги, которые есть у ваших конкурентов, но отсутствуют в открытом прайсе вашего салона.</div>
        <div class="table-wrap">
          <table>
            <thead><tr><th>Услуга</th><th class="num">У конкурентов</th><th class="num">Цены у конкурентов</th></tr></thead>
            <tbody>
              ${miss.length ? miss.map(m => `
                <tr>
                  <td><strong>${esc(m.title)}</strong></td>
                  <td class="num">${m.compsWith} из ${m.totalComps}</td>
                  <td class="num">от ${rub(m.fromPrice)} до ${rub(m.toPrice)}</td>
                </tr>
              `).join('') : '<tr><td colspan="3" class="muted">Все основные популярные услуги конкурентов уже есть в вашем прайсе.</td></tr>'}
            </tbody>
          </table>
        </div>`;
      if (animate) triggerPanelAnimation(body);
      return;
    }

    if (pricingSubTab === 'shifts') {
      const counts = new Map();
      shifts.forEach(s => {
        const key = String(s.companyId);
        counts.set(key, (counts.get(key) || 0) + 1);
      });
      if (priceShiftsFilter !== 'all' && !(counts.get(priceShiftsFilter) > 0 && comps.some(c => String(c.companyId) === priceShiftsFilter))) {
        priceShiftsFilter = 'all';
      }

      body.innerHTML = `
        <div class="filter-bar" style="margin-bottom:12px;">
          <button type="button" class="chip-btn ${priceShiftsFilter === 'all' ? 'active' : ''}" data-psflt="all">Все (${shifts.length})</button>
          ${comps.map(c => {
            const key = String(c.companyId);
            const cnt = counts.get(key) || 0;
            return `<button type="button" class="chip-btn ${priceShiftsFilter === key ? 'active' : ''}" data-psflt="${key}" ${cnt === 0 ? 'disabled aria-disabled="true"' : ''}>${esc(c.name)} (${cnt})</button>`;
          }).join('')}
        </div>
        <div id="priceShiftsListHost" class="feed-list"></div>`;

      renderPriceShiftsList(shifts, shiftDays, false);
      body.querySelectorAll('[data-psflt]:not(:disabled)').forEach(b => {
        b.addEventListener('click', () => {
          const next = b.dataset.psflt;
          if (priceShiftsFilter === next) return;
          priceShiftsFilter = next;
          body.querySelectorAll('[data-psflt]').forEach(x => x.classList.toggle('active', x === b));
          renderPriceShiftsList(shifts, shiftDays, true);
        });
      });
      if (animate) triggerPanelAnimation(body);
      return;
    }

    // Tab 1: Сравнение цен
    body.innerHTML = `
      ${topDiv.length ? `
        <div style="margin-bottom:14px;">
          <div class="field-label" style="margin-bottom:8px;">Самые большие расхождения по ценам</div>
          <div class="three-col">
            ${topDiv.map(t => `
              <div class="rating-pill-card">
                <div style="font-weight:700; font-size:13px;">${esc(t.title)}</div>
                <div style="display:flex; align-items:baseline; justify-content:space-between; gap:8px; margin-top:4px;">
                  <span class="muted" style="font-size:12px;">Вы: <strong>${rub(t.myPrice)}</strong> · рынок: ${rub(t.competitorsAvgPrice)}</span>
                  <span class="badge ${t.diffPct < 0 ? 'warn' : 'ok'}">${t.diffPct > 0 ? '+' : ''}${t.diffPct}%</span>
                </div>
              </div>
            `).join('')}
          </div>
        </div>` : ''}

      <div class="table-wrap">
        <table>
          <thead>
            <tr>
              <th>Ваша услуга</th>
              <th class="num">Ваша цена</th>
              <th class="num">В среднем у конкурентов</th>
              <th class="num" title="Минус — вы дешевле конкурентов, плюс — дороже">Разница vs конкуренты</th>
              <th class="num">Диапазон цен</th>
              <th style="text-align:right;">Действия</th>
            </tr>
          </thead>
          <tbody>
            ${rows.length ? rows.map(r => {
              const hasDiff = r.diffPct != null;
              const cls = !hasDiff ? 'neutral' : (r.diffPct <= -12 ? 'warn' : (r.diffPct >= 15 ? 'ok' : 'neutral'));
              const diffHtml = hasDiff
                ? `<span class="badge ${cls}">${r.diffPct > 0 ? '+' : ''}${r.diffPct}% (${r.diffRub > 0 ? '+' : ''}${rub(r.diffRub)})</span>`
                : '<span class="muted">нет аналогичной</span>';
              const rangeHtml = (r.fromPrice != null && r.toPrice != null)
                ? (r.fromPrice === r.toPrice ? rub(r.fromPrice) : `от ${rub(r.fromPrice)} до ${rub(r.toPrice)}`)
                : '—';
              return `<tr>
                <td><strong>${esc(r.title)}</strong></td>
                <td class="num"><strong>${esc(r.myPriceLabel || rub(r.myPrice))}</strong></td>
                <td class="num">${r.competitorsAvgPrice != null ? rub(r.competitorsAvgPrice) : '—'}</td>
                <td class="num">${diffHtml}</td>
                <td class="num muted">${rangeHtml}</td>
                <td style="text-align:right; white-space:nowrap;">
                  <button type="button" class="sm" data-edit-svc="${r.ownServiceId}">Изменить</button>
                  <button type="button" class="sm subtle-danger" data-del-svc="${r.ownServiceId}">Удалить</button>
                </td>
              </tr>`;
            }).join('') : '<tr><td colspan="6" class="muted">Пока нет добавленных услуг для сравнения. Нажмите «+ Добавить услугу» ниже.</td></tr>'}
          </tbody>
        </table>
        <div class="add-row-bar">
          <div style="display:flex; align-items:center; gap:10px; flex-wrap:wrap;">
            ${d.canAddMoreServices
              ? `<button type="button" class="primary sm" id="btnAddServiceRow">+ Добавить услугу</button>`
              : `<span class="muted" style="font-size:12.5px;">В вашем тарифе доступно ${d.servicesLimit} услуг в сравнении</span>`}
            ${!d.isTopTariff
              ? `<button type="button" class="sm" onclick="window.__nav('tariffs')">Нужно больше услуг →</button>`
              : ''}
          </div>
          <span class="muted" style="font-size:12px;">Минус в колонке «Разница» — вы дешевле конкурентов, плюс — дороже.</span>
        </div>
      </div>
      ${d.pricingConclusion ? `<div class="insight-footer" style="margin-top:14px;">${esc(d.pricingConclusion)}</div>` : ''}
    `;

    qs('btnAddServiceRow')?.addEventListener('click', () => openServiceRowModal(null));
    body.querySelectorAll('[data-edit-svc]').forEach(b => {
      b.addEventListener('click', () => {
        const sid = Number(b.dataset.editSvc);
        const existing = (lastPricingData.comparisons || []).find(x => x.ownServiceId === sid);
        openServiceRowModal(existing || null);
      });
    });
    body.querySelectorAll('[data-del-svc]').forEach(b => {
      b.addEventListener('click', async () => {
        try {
          await api(`/api/cabinet/pricing/rows/${b.dataset.delSvc}`, { method: 'DELETE' });
          clearClientCache();
          showToast('Услуга удалена из сравнения');
          const fresh = await api('/api/cabinet/pricing');
          lastPricingData = fresh;
          const cntBadge = qs('pricingUsedBadge');
          if (cntBadge) cntBadge.textContent = `Услуг в сравнении: ${fresh.usedServicesCount} из ${fresh.servicesLimit}`;
          const cmpBtn = mainEl.querySelector('[data-ptab="compare"]');
          if (cmpBtn) cmpBtn.textContent = `Сравнение цен (${(fresh.comparisons || []).length})`;
          const popBtn = mainEl.querySelector('[data-ptab="popular"]');
          if (popBtn) popBtn.textContent = `Популярные услуги (${(fresh.missingServices || []).length})`;
          const lblEl = qs('pricingLevelTitle');
          if (lblEl) lblEl.textContent = fresh.priceLevelLabel || 'Уровень цен';
          const noteEl = qs('pricingLevelNote');
          if (noteEl) noteEl.textContent = fresh.priceLevelNote || '';
          renderPricingTabBody(fresh, true);
          initSubtabSliders(mainEl, false);
        } catch (e) { showToast(e.message); }
      });
    });

    if (animate) triggerPanelAnimation(body);
  }

  async function renderPricing() {
    const d = await api('/api/cabinet/pricing');
    lastPricingData = d;
    const rows = d.comparisons || [];
    const miss = d.missingServices || [];
    const shifts = d.priceShifts30d || [];
    const cap = d.planCapabilities || {};
    const shiftDays = d.priceShiftDays || 30;

    mainEl.innerHTML = `
      <div class="card">
        <div class="card-head">
          <div>
            <h2 id="pricingLevelTitle">${esc(d.priceLevelLabel || 'Уровень цен')}</h2>
            <div id="pricingLevelNote" class="muted" style="font-size:13px; margin-top:2px;">${esc(d.priceLevelNote)}</div>
            ${renderFreshnessBar(cap)}
          </div>
          <span id="pricingUsedBadge" class="badge neutral">Услуг в сравнении: ${d.usedServicesCount} из ${d.servicesLimit}</span>
        </div>

        <div class="subtabs" id="pricingSubtabs">
          <button type="button" class="subtab ${pricingSubTab === 'compare' ? 'active' : ''}" data-ptab="compare">Сравнение цен (${rows.length})</button>
          <button type="button" class="subtab ${pricingSubTab === 'popular' ? 'active' : ''}" data-ptab="popular">Популярные услуги (${miss.length})</button>
          <button type="button" class="subtab ${pricingSubTab === 'shifts' ? 'active' : ''}" data-ptab="shifts">Изменения цен за ${shiftDays} дн. (${shifts.length})</button>
        </div>

        <div id="pricingTabBody"></div>
      </div>
    `;

    const bar = qs('pricingSubtabs');
    bar.querySelectorAll('[data-ptab]').forEach(btn => {
      btn.addEventListener('click', () => {
        const nextTab = btn.dataset.ptab;
        if (nextTab === pricingSubTab) return;
        pricingSubTab = nextTab;
        bar.querySelectorAll('[data-ptab]').forEach(b => b.classList.toggle('active', b === btn));
        moveSubtabSlider(bar, btn, true);
        renderPricingTabBody(lastPricingData, true);
      });
    });

    renderPricingTabBody(d, false);
    initSubtabSliders(mainEl, false);
  }

  function openServiceRowModal(existingRow) {
    const d = lastPricingData;
    if (!d) return;
    const isEdit = Boolean(existingRow);
    serviceRowModalTitle.textContent = isEdit ? `Изменить: ${existingRow.title}` : 'Добавить услугу в сравнение';
    serviceRowSaveBtn.textContent = isEdit ? 'Сохранить' : 'Добавить';

    const myCatalog = d.myCatalog || [];
    const comps = d.competitors || [];
    const compCatalogs = d.competitorCatalogs || {};

    const availableOwn = isEdit ? myCatalog : myCatalog.filter(s => !s.alreadyAdded);
    const selectedOwnId = isEdit ? existingRow.ownServiceId : (availableOwn.length ? availableOwn[0].id : null);
    const existingPairsMap = {};
    if (isEdit && existingRow.pairs) {
      existingRow.pairs.forEach(p => { existingPairsMap[String(p.compCompanyId)] = p.compServiceId; });
    }

    let html = `
      <div class="pair-row own-row">
        <div class="pair-salon">${esc(d.salonName || 'Ваш салон')} <span class="badge" style="margin-left:4px;">Вы</span></div>
        <select id="modalOwnServiceSel" ${isEdit ? 'disabled' : ''}>
          ${availableOwn.length
            ? availableOwn.map(s => `<option value="${s.id}" ${s.id === selectedOwnId ? 'selected' : ''}>${esc(s.name)} (${esc(s.priceLabel || rub(s.price))})</option>`).join('')
            : '<option value="">Все услуги вашего салона уже добавлены</option>'}
        </select>
      </div>
    `;

    comps.forEach(c => {
      const cat = compCatalogs[String(c.companyId)] || [];
      const picked = existingPairsMap[String(c.companyId)] ?? null;
      html += `
        <div class="pair-row">
          <div class="pair-salon" title="${esc(c.name)}">${esc(c.name)}</div>
          <select class="modal-comp-sel" data-comp-id="${c.companyId}">
            <option value="">— Нет аналогичной услуги —</option>
            ${cat.map(cs => `<option value="${cs.id}" ${picked === cs.id ? 'selected' : ''}>${esc(cs.name)} (${esc(cs.priceLabel || rub(cs.price))})</option>`).join('')}
          </select>
        </div>
      `;
    });

    serviceRowPairs.innerHTML = html;
    serviceRowSaveBtn.disabled = !selectedOwnId;

    let suggestSeq = 0;
    const loadSuggestionsForOwn = async (ownId) => {
      if (!ownId) return;
      const mySeq = ++suggestSeq;
      try {
        const sug = await api('/api/cabinet/pricing/suggest', {
          method: 'POST',
          body: JSON.stringify({ ownServiceId: Number(ownId) })
        });
        if (mySeq !== suggestSeq) return;
        serviceRowPairs.querySelectorAll('.modal-comp-sel').forEach(sel => {
          const cid = sel.dataset.compId;
          const matchId = sug && sug[cid];
          sel.value = matchId ? String(matchId) : '';
        });
      } catch (_) {}
    };

    const ownSel = qs('modalOwnServiceSel');
    if (ownSel && !isEdit) {
      ownSel.addEventListener('change', () => loadSuggestionsForOwn(ownSel.value));
      if (selectedOwnId) loadSuggestionsForOwn(selectedOwnId);
    }

    serviceRowModal.showModal();
  }

  // =========================================================================
  // 5. Мастера (3 вкладки, фото мастеров, фильтры по конкурентам — локальное обновление)
  // =========================================================================
  function renderMasterPhotoCell(m, eager = false) {
    if (m.hasPhoto && m.photoUrl) {
      return `<span class="master-avatar-wrap"><img class="master-avatar" src="${esc(m.photoUrl)}" alt="${esc(m.name)}" ${eager ? '' : 'loading="lazy" '}decoding="async" referrerpolicy="no-referrer" onerror="var p=this.parentElement;if(p){p.innerHTML='<span class=\\'master-no-photo\\'>Нет фото</span>';}"></span>`;
    }
    return '<span class="master-no-photo">Нет фото</span>';
  }

  function renderMastersTableHtml(list, period, showSalonName) {
    return `
      <div class="table-wrap">
        <table>
          <thead>
            <tr>
              <th>Мастер</th>
              <th>Фото в записи</th>
              <th class="num">Загрузка (${period} дн.)</th>
              <th class="num">Дней без свободных окон</th>
            </tr>
          </thead>
          <tbody>
            ${list.length ? list.map((m, idx) => {
              const subParts = [];
              if (showSalonName && m.salonName) subParts.push(esc(m.salonName));
              if (m.role) subParts.push(esc(m.role));
              return `
                <tr>
                  <td>
                    <strong>${esc(m.name)}</strong>
                    ${subParts.length ? `<div class="muted" style="font-size:12px;">${subParts.join(' · ')}</div>` : ''}
                  </td>
                  <td>${renderMasterPhotoCell(m, idx < 10)}</td>
                  <td class="num">${m.avgLoad7d != null ? m.avgLoad7d + '%' : '—'}</td>
                  <td class="num">${m.zeroSlotsDays >= 3 ? '<span class="badge bad">' + m.zeroSlotsDays + ' дн.</span>' : m.zeroSlotsDays}</td>
                </tr>
              `;
            }).join('') : '<tr><td colspan="4" class="muted">Мастера в онлайн-записи не найдены.</td></tr>'}
          </tbody>
        </table>
      </div>`;
  }

  function renderCompMastersTable(compMasters, period, animate = false) {
    const host = qs('compMastersTableHost');
    if (!host) return;
    const isAll = compMastersFilter === 'all';
    const filtered = isAll
      ? compMasters
      : compMasters.filter(m => String(m.companyId) === compMastersFilter);
    host.innerHTML = renderMastersTableHtml(filtered, period, isAll);
    if (animate) triggerPanelAnimation(host);
  }

  function renderHrEventsList(hr, hrDays, animate = false) {
    const host = qs('hrEventsListHost');
    if (!host) return;
    const filtered = hrEventsFilter === 'all'
      ? hr
      : hr.filter(e => String(e.companyId) === hrEventsFilter);
    host.innerHTML = filtered.length ? filtered.map(e => `
      <div class="feed-item">
        <div style="display:flex; justify-content:space-between; gap:8px; align-items:center; flex-wrap:wrap;">
          <strong>${esc(e.salonName)}</strong>
          <div style="display:flex; align-items:center; gap:8px;">
            <span class="badge ${e.eventType === 'JOINED' ? 'ok' : 'warn'}">${esc(e.eventLabel)} · ${esc(e.date)}</span>
            <button type="button" class="text-link" onclick="window.__nav('competitors')">Подробнее →</button>
          </div>
        </div>
        <div class="muted" style="font-size:12.5px; margin-top:3px;">${esc(e.masters)}</div>
      </div>
    `).join('') : `<div class="muted">За последние ${hrDays} дней изменений состава мастеров у отслеживаемых конкурентов не зафиксировано.</div>`;
    if (animate) triggerPanelAnimation(host);
  }

  function renderTeamTabBody(d, animate = false) {
    const body = qs('teamTabBody');
    if (!body || !d) return;
    const masters = d.myMasters || [];
    const compMasters = d.competitorMasters || [];
    const comps = d.competitors || [];
    const hr = d.hrEvents || [];
    const period = d.loadPeriodDays || 7;
    const hrDays = d.hrPeriodDays || 14;
    const noPhotoCnt = masters.filter(m => !m.hasPhoto).length;
    const zeroStreakCnt = masters.filter(m => (m.zeroSlotsDays || 0) >= 3).length;

    if (teamSubTab === 'compMasters') {
      const counts = new Map();
      compMasters.forEach(m => {
        const key = String(m.companyId);
        counts.set(key, (counts.get(key) || 0) + 1);
      });
      if (compMastersFilter !== 'all' && !(counts.get(compMastersFilter) > 0 && comps.some(c => String(c.companyId) === compMastersFilter))) {
        compMastersFilter = 'all';
      }

      body.innerHTML = `
        <div class="filter-bar" style="margin-bottom:12px;">
          <button type="button" class="chip-btn ${compMastersFilter === 'all' ? 'active' : ''}" data-cmflt="all">Все (${compMasters.length})</button>
          ${comps.map(c => {
            const key = String(c.companyId);
            const cnt = counts.get(key) || 0;
            return `<button type="button" class="chip-btn ${compMastersFilter === key ? 'active' : ''}" data-cmflt="${key}" ${cnt === 0 ? 'disabled aria-disabled="true"' : ''}>${esc(c.name)} (${cnt})</button>`;
          }).join('')}
        </div>
        <div id="compMastersTableHost"></div>`;

      renderCompMastersTable(compMasters, period, false);
      body.querySelectorAll('[data-cmflt]:not(:disabled)').forEach(b => {
        b.addEventListener('click', () => {
          const next = b.dataset.cmflt;
          if (compMastersFilter === next) return;
          compMastersFilter = next;
          body.querySelectorAll('[data-cmflt]').forEach(x => x.classList.toggle('active', x === b));
          renderCompMastersTable(compMasters, period, true);
        });
      });
      if (animate) triggerPanelAnimation(body);
      return;
    }

    if (teamSubTab === 'hr') {
      const counts = new Map();
      hr.forEach(e => {
        const key = String(e.companyId);
        counts.set(key, (counts.get(key) || 0) + 1);
      });
      if (hrEventsFilter !== 'all' && !(counts.get(hrEventsFilter) > 0 && comps.some(c => String(c.companyId) === hrEventsFilter))) {
        hrEventsFilter = 'all';
      }

      body.innerHTML = `
        <div class="filter-bar" style="margin-bottom:12px;">
          <button type="button" class="chip-btn ${hrEventsFilter === 'all' ? 'active' : ''}" data-hrflt="all">Все (${hr.length})</button>
          ${comps.map(c => {
            const key = String(c.companyId);
            const cnt = counts.get(key) || 0;
            return `<button type="button" class="chip-btn ${hrEventsFilter === key ? 'active' : ''}" data-hrflt="${key}" ${cnt === 0 ? 'disabled aria-disabled="true"' : ''}>${esc(c.name)} (${cnt})</button>`;
          }).join('')}
        </div>
        <div id="hrEventsListHost" class="feed-list"></div>
        ${!d.hasHrAddon ? `
          <div class="lock-box" style="margin-top:12px;">
            <div>
              <strong>Нужно больше информации о мастерах на рынке?</strong>
              <div class="muted" style="font-size:12.5px;">Помощник «Охотник за головами (HR)» отслеживает выходы и уходы мастеров по всему городу и помогает находить сильных специалистов.</div>
            </div>
            <button type="button" class="primary sm" onclick="window.__nav('addons')">Смотреть HR-помощника →</button>
          </div>` : ''}
      `;

      renderHrEventsList(hr, hrDays, false);
      body.querySelectorAll('[data-hrflt]:not(:disabled)').forEach(b => {
        b.addEventListener('click', () => {
          const next = b.dataset.hrflt;
          if (hrEventsFilter === next) return;
          hrEventsFilter = next;
          body.querySelectorAll('[data-hrflt]').forEach(x => x.classList.toggle('active', x === b));
          renderHrEventsList(hr, hrDays, true);
        });
      });
      if (animate) triggerPanelAnimation(body);
      return;
    }

    const mastersConclusion = noPhotoCnt > 0 || zeroStreakCnt > 0
      ? `Обратите внимание: ${noPhotoCnt > 0 ? `у ${noPhotoCnt} ${pluralRu(noPhotoCnt, 'мастера', 'мастеров', 'мастеров')} нет фото в онлайн-записи (добавление фото повышает конверсию)` : ''}${noPhotoCnt > 0 && zeroStreakCnt > 0 ? '; ' : ''}${zeroStreakCnt > 0 ? `${zeroStreakCnt} ${pluralRu(zeroStreakCnt, 'мастер', 'мастера', 'мастеров')} без свободных окон 3+ дня подряд` : ''}.`
      : 'У всех активных мастеров заполнены профили и открыта запись.';

    body.innerHTML = `
      ${renderMastersTableHtml(masters, period, false)}
      <div class="insight-footer" style="margin-top:14px;">${esc(mastersConclusion)}</div>`;
    if (animate) triggerPanelAnimation(body);
  }

  async function renderTeam() {
    const d = await api('/api/cabinet/team-reviews?unansweredOnly=false');
    const masters = d.myMasters || [];
    const compMasters = d.competitorMasters || [];
    const hr = d.hrEvents || [];
    if (!['masters', 'compMasters', 'hr'].includes(teamSubTab)) {
      teamSubTab = 'masters';
    }

    mainEl.innerHTML = `
      <div class="card">
        <div class="subtabs" id="teamSubtabs">
          <button type="button" class="subtab ${teamSubTab === 'masters' ? 'active' : ''}" data-ttab="masters">Ваши мастера (${masters.length})</button>
          <button type="button" class="subtab ${teamSubTab === 'compMasters' ? 'active' : ''}" data-ttab="compMasters">Мастера конкурентов (${compMasters.length})</button>
          <button type="button" class="subtab ${teamSubTab === 'hr' ? 'active' : ''}" data-ttab="hr">HR изменения конкурентов (${hr.length})</button>
        </div>
        <div id="teamTabBody"></div>
      </div>
    `;

    const bar = qs('teamSubtabs');
    bar.querySelectorAll('[data-ttab]').forEach(btn => {
      btn.addEventListener('click', () => {
        const nextTab = btn.dataset.ttab;
        if (nextTab === teamSubTab) return;
        teamSubTab = nextTab;
        bar.querySelectorAll('[data-ttab]').forEach(b => b.classList.toggle('active', b === btn));
        moveSubtabSlider(bar, btn, true);
        renderTeamTabBody(d, true);
      });
    });

    renderTeamTabBody(d, false);
    initSubtabSliders(mainEl, false);
  }

  // =========================================================================
  // 6. Отзывы (локальное обновление вкладок и фильтров без перерисовки шапки)
  // =========================================================================
  function renderOwnReviewsList(myRevs, animate = false) {
    const host = qs('reviewsListHost');
    if (!host) return;
    const filteredOwn = ownReviewsFilter === 'unanswered'
      ? myRevs.filter(r => !r.hasReply)
      : (ownReviewsFilter === 'low' ? myRevs.filter(r => r.rating <= 2) : myRevs);

    host.innerHTML = filteredOwn.length ? filteredOwn.map(r => `
      <div class="review-card ${r.rating <= 3 ? 'low' : ''}">
        <div style="display:flex; justify-content:space-between; gap:8px; flex-wrap:wrap; align-items:center;">
          <strong>${esc(r.author)} · ${r.rating}★ <span class="muted" style="font-weight:500;">(${esc(r.source)})</span></strong>
          <div style="display:flex; align-items:center; gap:8px; flex-wrap:wrap;">
            <span class="badge ${r.hasReply ? 'ok' : 'warn'}">${r.hasReply ? 'Есть ответ' : 'Без ответа'}</span>
            <span class="muted" style="font-size:12px;">${esc(r.date)}</span>
            ${r.url ? `<a href="${esc(r.url)}" target="_blank" rel="noopener noreferrer" style="font-size:12px;">Открыть в ${esc(r.source === '2ГИС' ? '2ГИС' : 'Яндексе')} →</a>` : ''}
          </div>
        </div>
        <div style="font-size:13.5px;">${esc(r.text)}</div>
      </div>
    `).join('') : '<div class="muted">По выбранному фильтру отзывов нет.</div>';
    if (animate) triggerPanelAnimation(host);
  }

  function renderCompReviewsList(compRevs, animate = false) {
    const host = qs('reviewsListHost');
    if (!host) return;
    const filtered = compReviewsFilter === 'low' ? compRevs.filter(r => r.rating <= 2) : compRevs;

    host.innerHTML = filtered.length ? filtered.map(r => `
      <div class="review-card ${r.rating <= 2 ? 'low' : ''}">
        <div style="display:flex; justify-content:space-between; gap:8px; flex-wrap:wrap;">
          <strong>${esc(r.salonName)} · ${r.rating}★ <span class="muted" style="font-weight:500;">(${esc(r.author || 'Клиент')})</span></strong>
          <div style="display:flex; align-items:center; gap:8px;">
            <span class="muted" style="font-size:12px;">${esc(r.source)} · ${esc(r.date)}</span>
            ${r.url ? `<a href="${esc(r.url)}" target="_blank" rel="noopener noreferrer" style="font-size:12px;">Открыть →</a>` : ''}
          </div>
        </div>
        <div style="font-size:13.5px;">${esc(r.text)}</div>
      </div>
    `).join('') : '<div class="muted">За последние 90 дней подходящих отзывов о конкурентах не найдено.</div>';
    if (animate) triggerPanelAnimation(host);
  }

  function renderReviewsTabBody(d, animate = false) {
    const body = qs('reviewsTabBody');
    if (!body || !d) return;
    const myRevs = d.myReviews || [];
    const compRevs = d.competitorReviews || d.competitorLowReviews || [];
    const unansweredCnt = d.unansweredCount ?? myRevs.filter(r => !r.hasReply).length;
    const myLowCnt = myRevs.filter(r => r.rating <= 2).length;
    const compLowCnt = compRevs.filter(r => r.rating <= 2).length;

    if (reviewsSubTab === 'competitors') {
      body.innerHTML = `
        <div class="filter-bar" style="margin-bottom:12px;">
          <button type="button" class="chip-btn ${compReviewsFilter === 'all' ? 'active' : ''}" data-cflt="all">Все отзывы (${compRevs.length})</button>
          <button type="button" class="chip-btn ${compReviewsFilter === 'low' ? 'active' : ''}" data-cflt="low">Только негатив 1–2★ (${compLowCnt})</button>
        </div>
        <div id="reviewsListHost" class="feed-list"></div>
        ${compLowCnt > 0 ? `<div class="insight-footer" style="margin-top:12px;">У отслеживаемых конкурентов за 90 дней найдено ${compLowCnt} негативных отзывов (1–2★) — изучите частые жалобы клиентов, чтобы выгодно отличаться сервисом.</div>` : ''}
      `;
      renderCompReviewsList(compRevs, false);
      body.querySelectorAll('[data-cflt]').forEach(b => b.addEventListener('click', () => {
        if (compReviewsFilter === b.dataset.cflt) return;
        compReviewsFilter = b.dataset.cflt;
        body.querySelectorAll('[data-cflt]').forEach(x => x.classList.toggle('active', x === b));
        renderCompReviewsList(compRevs, true);
      }));
      if (animate) triggerPanelAnimation(body);
      return;
    }

    body.innerHTML = `
      <div class="filter-bar" style="margin-bottom:12px;">
        <button type="button" class="chip-btn ${ownReviewsFilter === 'all' ? 'active' : ''}" data-oflt="all">Все (${myRevs.length})</button>
        <button type="button" class="chip-btn ${ownReviewsFilter === 'unanswered' ? 'active' : ''}" data-oflt="unanswered">Без ответа (${unansweredCnt})</button>
        <button type="button" class="chip-btn ${ownReviewsFilter === 'low' ? 'active' : ''}" data-oflt="low">Только 1–2★ (${myLowCnt})</button>
      </div>
      <div id="reviewsListHost" class="feed-list"></div>
      ${unansweredCnt > 0 ? `<div class="insight-footer" style="margin-top:12px;">Без ответа остаются ${unansweredCnt} из ${myRevs.length} последних отзывов. Ответы на отзывы повышают доверие новых клиентов и позиции в поиске карт.</div>` : ''}
    `;
    renderOwnReviewsList(myRevs, false);
    body.querySelectorAll('[data-oflt]').forEach(b => b.addEventListener('click', () => {
      if (ownReviewsFilter === b.dataset.oflt) return;
      ownReviewsFilter = b.dataset.oflt;
      body.querySelectorAll('[data-oflt]').forEach(x => x.classList.toggle('active', x === b));
      renderOwnReviewsList(myRevs, true);
    }));
    if (animate) triggerPanelAnimation(body);
  }

  async function renderReviews() {
    const d = await api('/api/cabinet/team-reviews?unansweredOnly=false');
    const myRevs = d.myReviews || [];
    const compRevs = d.competitorReviews || d.competitorLowReviews || [];
    const rs = d.ratingsSummary || {};
    const unansweredCnt = d.unansweredCount ?? myRevs.filter(r => !r.hasReply).length;

    mainEl.innerHTML = `
      <section class="ratings-strip">
        <div class="rating-pill-card">
          <div class="kpi-label">Яндекс Карты</div>
          <div style="display:flex; align-items:baseline; justify-content:space-between; gap:8px;">
            <strong class="rating-val" style="font-size:20px;">${rs.yandexRating != null ? rs.yandexRating + '★' : 'нет рейтинга'}</strong>
            <span class="muted" style="font-size:12.5px;">${rs.yandexReviews ?? 0} отзывов</span>
          </div>
          ${rs.yandexUrl ? `<a href="${esc(rs.yandexUrl)}" target="_blank" rel="noopener noreferrer" style="font-size:12px;">Открыть карточку →</a>` : ''}
        </div>
        <div class="rating-pill-card">
          <div class="kpi-label">2ГИС</div>
          <div style="display:flex; align-items:baseline; justify-content:space-between; gap:8px;">
            <strong class="rating-val" style="font-size:20px;">${rs.twoGisRating != null ? rs.twoGisRating + '★' : 'нет рейтинга'}</strong>
            <span class="muted" style="font-size:12.5px;">${rs.twoGisReviews ?? 0} отзывов</span>
          </div>
          ${rs.twoGisUrl ? `<a href="${esc(rs.twoGisUrl)}" target="_blank" rel="noopener noreferrer" style="font-size:12px;">Открыть карточку →</a>` : ''}
        </div>
        <div class="rating-pill-card">
          <div class="kpi-label">Работа с отзывами</div>
          <div style="display:flex; align-items:baseline; justify-content:space-between; gap:8px;">
            <strong class="rating-val" style="font-size:20px;">${unansweredCnt}</strong>
            <span class="muted" style="font-size:12.5px;">без ответа из ${myRevs.length}</span>
          </div>
          <span class="muted" style="font-size:12px;">Новых за 90 дней: ${rs.reviews90d ?? 0}</span>
        </div>
      </section>

      <div class="card">
        <div class="subtabs" id="reviewsSubtabs">
          <button type="button" class="subtab ${reviewsSubTab === 'own' ? 'active' : ''}" data-rtab="own">Ваши отзывы (${myRevs.length})</button>
          <button type="button" class="subtab ${reviewsSubTab === 'competitors' ? 'active' : ''}" data-rtab="competitors">Отзывы о конкурентах (${compRevs.length})</button>
        </div>
        <div id="reviewsTabBody"></div>
      </div>
    `;

    const bar = qs('reviewsSubtabs');
    bar.querySelectorAll('[data-rtab]').forEach(btn => {
      btn.addEventListener('click', () => {
        const nextTab = btn.dataset.rtab;
        if (nextTab === reviewsSubTab) return;
        reviewsSubTab = nextTab;
        bar.querySelectorAll('[data-rtab]').forEach(b => b.classList.toggle('active', b === btn));
        moveSubtabSlider(bar, btn, true);
        renderReviewsTabBody(d, true);
      });
    });

    renderReviewsTabBody(d, false);
    initSubtabSliders(mainEl, false);
  }

  // =========================================================================
  // 7. Отчёты (актуальный PDF + дата следующего + «Что внутри отчёта» + пустое состояние)
  // =========================================================================
  async function renderReports() {
    const list = await api('/api/cabinet/reports');
    const latest = list.length ? list[0] : null;
    const older = list.length > 1 ? list.slice(1) : [];
    const cap = (currentWorkspace && currentWorkspace.planCapabilities) || {};

    mainEl.innerHTML = `
      <div class="card" style="border-color:var(--accent-border);">
        <div class="card-head no-divider">
          <div>
            <h2>${latest ? 'Актуальный отчёт от Пикси' : `Актуальный отчёт по данным на ${esc(cap.snapshotDateLabel || 'сегодня')}`}</h2>
            <div class="muted" style="font-size:13px; margin-top:4px;">
              ${latest
                ? `${esc(latest.title)} · ${esc(latest.createdAt)} · ${latest.sizeKb} КБ`
                : 'Сводка по вашему салону и отслеживаемым конкурентам в удобном PDF-формате.'}
            </div>
            ${cap.nextUpdateDateLabel ? `<div class="muted" style="font-size:12.5px; margin-top:3px;">Следующий отчёт по вашему тарифу — <strong>${esc(cap.nextUpdateDateLabel)}</strong> (${esc(cap.cadenceLabel || '')})</div>` : ''}
          </div>
          <div style="display:flex; gap:8px; flex-wrap:wrap;">
            <button type="button" id="btnInsideReport">Что внутри отчёта</button>
            <a class="btn-link primary" href="${esc(urlOf(latest ? '/api/cabinet/reports/' + latest.id + '/pdf' : '/api/cabinet/reports/latest/pdf'))}" target="_blank">Скачать PDF</a>
          </div>
        </div>
      </div>

      <div class="card">
        <div class="card-head">
          <h3>Прошлые отчёты</h3>
          <span class="badge neutral">${older.length}</span>
        </div>
        ${older.length ? `
          <div class="table-wrap">
            <table>
              <thead><tr><th>Дата</th><th>Отчёт</th><th class="num">Размер</th><th>Файл</th></tr></thead>
              <tbody>
                ${older.map(r => `
                  <tr>
                    <td>${esc(r.createdAt)}</td>
                    <td><strong>${esc(r.title)}</strong> ${r.isFirstReport ? '<span class="badge">Первый отчёт</span>' : ''}</td>
                    <td class="num">${r.sizeKb} КБ</td>
                    <td><a class="btn-link sm" href="${esc(urlOf('/api/cabinet/reports/' + r.id + '/pdf'))}" target="_blank">Скачать PDF</a></td>
                  </tr>
                `).join('')}
              </tbody>
            </table>
          </div>
        ` : `
          <div class="empty-state">
            <img src="${esc(urlOf('/assets/pixie/pixie_logo_base.png'))}" alt="Пикси">
            <h3>История отчётов скоро появится</h3>
            <p>Здесь будут храниться все прошлые выпуски, чтобы вы могли сравнить загрузку, цены и отзывы за прошлые недели и месяцы.</p>
          </div>
        `}
      </div>
    `;

    qs('btnInsideReport')?.addEventListener('click', () => {
      openConfirmModal({
        title: 'Что внутри PDF-отчёта Пикси',
        bodyHtml: `<ul style="margin:0; padding-left:18px; display:flex; flex-direction:column; gap:7px; font-size:13.5px;">
          <li><strong>Краткая сводка:</strong> главные цифры по загрузке, ценам и отзывам за период.</li>
          <li><strong>Сравнение загрузки:</strong> ваш салон против ближайших конкурентов по дням.</li>
          <li><strong>Прайс и расхождения:</strong> по каким услугам вы дешевле или дороже рынка.</li>
          <li><strong>Команда и карты:</strong> рейтинги на Яндексе и 2ГИС, незакрытые отзывы и кадровые события у конкурентов.</li>
          <li><strong>Рекомендации Пикси:</strong> конкретные шаги на ближайшую неделю.</li>
        </ul>`,
        okLabel: 'Понятно',
        hideCancel: true,
        onOk: async () => {}
      });
    });
  }

  // =========================================================================
  // 8. Тариф и оплата (баннер тестового режима + спокойная кнопка отключения с подтверждением)
  // =========================================================================
  async function renderTariffs() {
    const d = await api('/api/cabinet/billing');
    updateSidebarWorkspace(d.workspace);
    const ws = d.workspace;
    const plans = d.plans || [];
    const freeUntil = d.testModeFreeUntil || '1 февраля 2027 года';

    mainEl.innerHTML = `
      <div class="test-mode-notice">
        <strong>Тестовый режим:</strong> все тарифы и функции сейчас работают <strong>бесплатно до ${esc(freeUntil)}</strong>. Оплата раз в месяц, автопродление включено — отключить можно в любой момент.
      </div>

      <div class="card">
        <div class="card-head">
          <div>
            <h2>Текущий тариф: «${esc(ws.tariffName)}»</h2>
            <div class="muted" style="font-size:13px; margin-top:2px;">
              Активен до ${esc(ws.paidUntil)} · ${ws.autoRenew ? 'автопродление включено' : 'автопродление отключено'}
            </div>
          </div>
          ${ws.autoRenew
            ? `<button type="button" class="subtle-danger sm" id="btnCancelSub">Отключить подписку</button>`
            : '<span class="badge warn">Отключена с конца периода</span>'}
        </div>

        <div class="three-col">
          ${plans.map(p => {
            const isCur = p.code === ws.tariffCode;
            return `<div class="tariff-card ${p.popular ? 'popular' : ''} ${isCur ? 'current' : ''}">
              <div class="tariff-head">
                <img src="${esc(urlOf(p.mascotAsset))}" alt="${esc(p.nameRu)}">
                <div>
                  <div class="tariff-name">${esc(p.nameRu)} ${p.popular ? '<span class="badge">Популярный</span>' : ''}</div>
                  <div class="muted" style="font-size:12.5px;">${esc(p.tagline)}</div>
                </div>
              </div>
              <div class="tariff-price">${p.priceRubMonth.toLocaleString('ru-RU')} ₽ <span>/ месяц</span></div>
              <div class="muted" style="font-size:12.5px;">Отчёты: <strong>${esc(p.reportCadence)}</strong></div>
              <ul class="tariff-list">${p.features.map(f => `<li>${esc(f)}</li>`).join('')}</ul>
              ${isCur
                ? '<button type="button" disabled class="full-width">Ваш текущий тариф</button>'
                : `<button type="button" class="primary full-width" data-pick-tariff="${esc(p.code)}" data-tariff-title="${esc(p.nameRu)}" data-tariff-price="${p.priceRubMonth}">Выбрать «${esc(p.nameRu)}»</button>`}
            </div>`;
          }).join('')}
        </div>
      </div>
    `;

    qs('btnCancelSub')?.addEventListener('click', () => {
      openConfirmModal({
        title: 'Отключить автопродление подписки?',
        bodyHtml: `<p style="margin:0;">Доступ к тарифу <strong>«${esc(ws.tariffName)}»</strong> сохранится до конца оплаченного периода (${esc(ws.paidUntil)}). После этого списаний не будет, а подписку можно будет включить снова в любой момент.</p>`,
        okLabel: 'Отключить автопродление',
        okClass: 'danger',
        onOk: async () => {
          await api('/api/cabinet/billing/cancel', { method: 'POST' });
          clearClientCache();
          showToast('Автопродление отключено. Доступ сохранится до конца периода.');
          await renderTariffs();
        }
      });
    });

    mainEl.querySelectorAll('[data-pick-tariff]').forEach(btn => {
      btn.addEventListener('click', () => {
        const code = btn.dataset.pickTariff;
        const title = btn.dataset.tariffTitle;
        const price = Number(btn.dataset.tariffPrice);
        openPayModal({
          title: `Переход на тариф «${title}»`,
          summaryHtml: `Тариф <strong>«${esc(title)}»</strong> — <strong>${price.toLocaleString('ru-RU')} ₽ / месяц</strong>.`,
          noteText: 'После подтверждения тариф активируется сразу. Отключить автопродление можно в любой момент.',
          confirmLabel: 'Подключить тариф',
          onConfirm: async () => {
            await api('/api/cabinet/billing/tariff', { method: 'POST', body: JSON.stringify({ tariffCode: code }) });
            clearClientCache();
            showToast(`Тариф «${title}» активирован!`);
            await renderTariffs();
          }
        });
      });
    });
  }

  // =========================================================================
  // 9. Дополнительные опции («Входит в тариф» + 3 в ряд + выбор параметров перед оплатой)
  // =========================================================================
  async function renderAddons() {
    const [d, compData] = await Promise.all([
      api('/api/cabinet/billing'),
      api('/api/cabinet/competitors').catch(() => ({ competitors: [] }))
    ]);
    const addons = d.addons || [];
    const included = d.includedHelpers || [];
    const trackedComps = (compData && compData.competitors) || [];
    const currentPlan = d.workspace ? d.workspace.tariffCode : 'rhythm';

    const includedHtml = included.length ? `
      <div class="card">
        <div class="card-head">
          <div>
            <h3>Входит в тариф</h3>
            <div class="muted" style="font-size:12.5px; margin-top:2px;">Помощники, которые доступны без отдельной доплаты</div>
          </div>
        </div>
        <div class="included-grid">
          ${included.map(h => {
            const activeOnPlan = Array.isArray(h.includedInTariffs)
              ? h.includedInTariffs.includes(currentPlan)
              : (h.code === 'system_assistant' || h.code === 'helper_support' || currentPlan !== 'pulse');
            const availLabel = h.availabilityLabel || h.includedInLabel || '';
            return `<div class="addon-card included-card">
              <div style="display:flex; gap:12px; align-items:flex-start;">
                ${addonIconHtml(h.iconKey)}
                <div>
                  <div style="display:flex; align-items:center; gap:8px; flex-wrap:wrap;">
                    <strong>${esc(h.title)}</strong>
                    ${availLabel ? `<span class="badge ${activeOnPlan ? 'ok' : 'neutral'}">${esc(availLabel)}</span>` : ''}
                  </div>
                  <div class="muted" style="font-size:12.5px; margin-top:4px;">${esc(h.subtitle)}</div>
                </div>
              </div>
              <div style="display:flex; justify-content:flex-end;">
                ${activeOnPlan
                  ? '<span class="badge ok">Активно на вашем тарифе</span>'
                  : '<button type="button" class="sm" onclick="window.__nav(\'tariffs\')">Доступно с тарифа «Ритм» →</button>'}
              </div>
            </div>`;
          }).join('')}
        </div>
      </div>` : '';

    const renderAddonGroup = (groupKey, title, gridClass) => {
      const items = addons.filter(a => a.group === groupKey);
      return `<div class="card">
        <div class="card-head"><h3>${title}</h3></div>
        <div class="${gridClass}">
          ${items.map(a => `
            <div class="addon-card">
              <div style="display:flex; gap:12px; align-items:flex-start;">
                ${addonIconHtml(a.iconKey)}
                <div style="flex:1; min-width:0;">
                  <div style="display:flex; justify-content:space-between; gap:8px; align-items:flex-start; flex-wrap:wrap;">
                    <strong>${esc(a.title)}</strong>
                    <span class="badge">${a.options && a.options.length ? 'от ' : ''}${a.priceRub.toLocaleString('ru-RU')} ${esc(a.billingLabel)}</span>
                  </div>
                  <div class="muted" style="font-size:12.5px; margin-top:5px;">${esc(a.subtitle)}</div>
                </div>
              </div>
              <button type="button" class="sm primary" data-pick-addon="${esc(a.code)}">Подключить</button>
            </div>
          `).join('')}
        </div>
      </div>`;
    };

    mainEl.innerHTML =
      includedHtml +
      renderAddonGroup('MICRO', 'Микро-опции (подписка)', 'addon-grid') +
      renderAddonGroup('HELPER', 'Цифровые помощники Пикси', 'addon-grid-3') +
      renderAddonGroup('ONETIME', 'Разовые отчёты и аудиты', 'addon-grid');

    mainEl.querySelectorAll('[data-pick-addon]').forEach(btn => {
      btn.addEventListener('click', () => {
        const addon = addons.find(x => x.code === btn.dataset.pickAddon);
        if (!addon) return;
        openAddonPayModal(addon, trackedComps);
      });
    });
  }

  function openAddonPayModal(addon, trackedComps) {
    const hasOptions = Array.isArray(addon.options) && addon.options.length > 0;
    let selectedOptionKey = hasOptions ? addon.options[0].key : null;
    let selectedSalonId = trackedComps.length ? trackedComps[0].companyId : null;
    let selectedSalonName = trackedComps.length ? trackedComps[0].name : '';

    const updateSummary = () => {
      let price = addon.priceRub;
      let extraDesc = '';
      if (hasOptions) {
        const opt = addon.options.find(o => o.key === selectedOptionKey) || addon.options[0];
        price = opt.priceRub;
        extraDesc = `<br>Выбрано: <strong>${esc(opt.label)}</strong>`;
      }
      if (addon.requiresSalonPick && selectedSalonName) {
        extraDesc += `<br>Салон: <strong>«${esc(selectedSalonName)}»</strong>`;
      }
      payModalSummary.innerHTML = `<strong>${esc(addon.title)}</strong> — <strong>${price.toLocaleString('ru-RU')} ${esc(addon.billingLabel)}</strong>${extraDesc}`;
    };

    let optionsHtml = '';
    if (hasOptions) {
      optionsHtml += `<div class="field-label">Выберите вариант</div>`;
      optionsHtml += addon.options.map((opt, idx) => `
        <label class="option-radio-card">
          <div style="display:flex; align-items:flex-start; gap:9px;">
            <input type="radio" name="addonOptRadio" value="${esc(opt.key)}" ${idx === 0 ? 'checked' : ''} style="width:auto; margin-top:3px;">
            <div>
              <div style="font-weight:600; font-size:13.5px;">${esc(opt.label)}</div>
              <div class="muted" style="font-size:12px;">${esc(opt.description || '')}</div>
            </div>
          </div>
          <strong style="white-space:nowrap; font-family:var(--font-mono);">${opt.priceRub.toLocaleString('ru-RU')} ${esc(addon.billingLabel)}</strong>
        </label>
      `).join('');
    }

    if (addon.requiresSalonPick) {
      optionsHtml += `
        <div class="field-label" style="margin-top:4px;">Выберите салон для проверки</div>
        ${trackedComps.length ? `
          <select id="addonSalonSelect">
            ${trackedComps.map(c => `<option value="${c.companyId}">${esc(c.name)} (${esc(c.address || '—')})</option>`).join('')}
          </select>
        ` : ''}
        <input type="search" id="addonSalonSearch" placeholder="Или найдите любой другой салон города (от 2 символов)…">
        <div id="addonSalonSearchResults" class="stack-sm"></div>
      `;
    }

    openPayModal({
      title: `Подключение: ${addon.title}`,
      summaryHtml: '',
      optionsHtml,
      noteText: 'После подтверждения опция будет оформлена и привязана к вашему кабинету.',
      confirmLabel: 'Подключить',
      onConfirm: async () => {
        if (addon.requiresSalonPick && !selectedSalonId && !selectedSalonName) {
          throw new Error('Выберите салон для проверки');
        }
        await api('/api/cabinet/billing/addon', {
          method: 'POST',
          body: JSON.stringify({
            addonCode: addon.code,
            optionKey: selectedOptionKey,
            targetCompanyId: addon.requiresSalonPick ? selectedSalonId : null,
            targetSalonName: addon.requiresSalonPick ? selectedSalonName : null
          })
        });
        clearClientCache();
        showToast(`Опция «${addon.title}» оформлена!`);
        await renderAddons();
      }
    });

    updateSummary();

    payModalOptions.querySelectorAll('input[name="addonOptRadio"]').forEach(radio => {
      radio.addEventListener('change', () => {
        selectedOptionKey = radio.value;
        updateSummary();
      });
    });

    const salonSel = qs('addonSalonSelect');
    if (salonSel) {
      salonSel.addEventListener('change', () => {
        selectedSalonId = Number(salonSel.value);
        const found = trackedComps.find(c => c.companyId === selectedSalonId);
        selectedSalonName = found ? found.name : '';
        updateSummary();
      });
    }

    const salonSearch = qs('addonSalonSearch');
    const salonRes = qs('addonSalonSearchResults');
    if (salonSearch && salonRes) {
      let timer = null;
      salonSearch.addEventListener('input', () => {
        clearTimeout(timer);
        const q = salonSearch.value.trim();
        if (q.length < 2) { salonRes.innerHTML = ''; return; }
        timer = setTimeout(async () => {
          try {
            const list = await api('/api/cabinet/competitors/search?q=' + encodeURIComponent(q), { noCache: true });
            salonRes.innerHTML = list.length ? list.slice(0, 5).map(c => `
              <div class="feed-item" style="display:flex; justify-content:space-between; align-items:center; gap:8px;">
                <div><strong>${esc(c.name)}</strong><div class="muted" style="font-size:11.5px;">${esc(c.address || '—')}</div></div>
                <button type="button" class="sm" data-pick-addon-salon="${c.companyId}" data-pick-addon-name="${esc(c.name)}">Выбрать</button>
              </div>
            `).join('') : '<div class="muted" style="font-size:12px;">Ничего не найдено</div>';
            salonRes.querySelectorAll('[data-pick-addon-salon]').forEach(b => {
              b.addEventListener('click', () => {
                selectedSalonId = Number(b.dataset.pickAddonSalon);
                selectedSalonName = b.dataset.pickAddonName;
                salonSearch.value = selectedSalonName;
                salonRes.innerHTML = '';
                updateSummary();
              });
            });
          } catch (_) {}
        }, 280);
      });
    }
  }

  // =========================================================================
  // 10. История операций (русские статусы + автопродление + тестовый режим)
  // =========================================================================
  async function renderHistory() {
    const d = await api('/api/cabinet/billing');
    const orders = d.orders || [];
    const freeUntil = d.testModeFreeUntil || '1 февраля 2027 года';

    mainEl.innerHTML = `
      <div class="card">
        <div class="card-head">
          <h2>История операций</h2>
          <span class="badge neutral">${orders.length}</span>
        </div>
        <div class="table-wrap">
          <table>
            <thead><tr><th>Дата</th><th>Операция</th><th class="num">Сумма</th><th>Статус</th></tr></thead>
            <tbody>
              ${orders.length ? orders.map(o => `
                <tr>
                  <td>${esc(o.date)}</td>
                  <td><strong>${esc(o.title)}</strong></td>
                  <td class="num">${rub(o.priceRub)}</td>
                  <td><span class="badge ok">${esc(o.statusRu || o.status)}</span></td>
                </tr>
              `).join('') : '<tr><td colspan="4" class="muted">Операций пока нет.</td></tr>'}
            </tbody>
          </table>
        </div>
        <div class="insight-footer" style="display:flex; align-items:center; justify-content:space-between; gap:10px; flex-wrap:wrap;">
          <span>Оплата раз в месяц, автопродление включено. Сервис работает в тестовом режиме — бесплатно до <strong>${esc(freeUntil)}</strong>.</span>
          <button type="button" class="sm" onclick="window.__nav('tariffs')">Управлять автопродлением →</button>
        </div>
      </div>
    `;
  }

  // =========================================================================
  // 11. Уведомления (скрытие дня недели на Горизонте + замок на сигналах + MAX статус)
  // =========================================================================
  async function renderNotifications() {
    const n = await api('/api/cabinet/notifications');
    const s = n.settings || {};
    const recs = n.recipients || [];
    const cap = n.planCapabilities || {};
    const isDaily = Boolean(cap.isLiveDaily);

    mainEl.innerHTML = `
      <div class="card">
        <div class="card-head">
          <h2>Каналы доставки и расписание</h2>
          <button type="button" class="primary" id="btnSaveNotifTop">Сохранить настройки</button>
        </div>
        <div class="channel-grid">
          <div class="channel-card">
            <div style="display:flex; justify-content:space-between; align-items:center;">
              <strong>Telegram</strong>
              <span class="badge ok">Основной канал</span>
            </div>
            <label style="display:flex; align-items:center; gap:8px; font-size:13px; opacity:0.82; cursor:not-allowed;">
              <input type="checkbox" id="chTg" checked disabled style="width:auto;"> Получать отчёты и сигналы в Telegram
            </label>
          </div>
          <div class="channel-card channel-card-dev">
            <div style="display:flex; justify-content:space-between; align-items:center;">
              <strong>Мессенджер MAX</strong>
              <span class="badge neutral">В разработке</span>
            </div>
            <div class="channel-dev-note">Канал находится в разработке</div>
          </div>
          <div class="channel-card channel-card-dev">
            <div style="display:flex; justify-content:space-between; align-items:center;">
              <strong>WhatsApp</strong>
              <span class="badge neutral">В разработке</span>
            </div>
            <div class="channel-dev-note">Канал находится в разработке</div>
          </div>
        </div>

        <div class="two-col" style="margin-top:4px;">
          <div class="stack-sm">
            ${isDaily ? `
              <div class="alert-info">На тарифе «Горизонт» отчёты приходят <strong>каждый день</strong>. Выберите удобное время доставки.</div>
              <input type="hidden" id="repDay" value="${s.reportDayOfWeek || 1}">
            ` : `
              <label class="field-label">День регулярного отчёта</label>
              <select id="repDay">
                ${['','Понедельник','Вторник','Среда','Четверг','Пятница','Суббота','Воскресенье'].map((lbl, idx) =>
                  idx ? `<option value="${idx}" ${s.reportDayOfWeek === idx ? 'selected' : ''}>${lbl}</option>` : ''
                ).join('')}
              </select>
            `}
            <label class="field-label">Время отправки (местное время салона)</label>
            <select id="repHour">
              ${Array.from(new Set([8,9,10,11,12,14,16,18, Number.isFinite(s.reportHour) ? s.reportHour : 9])).sort((a,b) => a - b)
                .map(h => `<option value="${h}" ${s.reportHour === h ? 'selected' : ''}>${String(h).padStart(2,'0')}:00</option>`).join('')}
            </select>
          </div>
          <div class="stack-sm">
            <div style="display:flex; align-items:center; justify-content:space-between; gap:8px;">
              <label class="field-label" style="margin:0;">Срочные сигналы в тот же день</label>
              ${n.realtimeAlertsAvailable
                ? '<span class="badge ok">Включено в тариф</span>'
                : '<span class="badge warn">🔒 Доступно на «Горизонте»</span>'}
            </div>
            ${n.realtimeAlertsAvailable ? `
              <label style="display:flex; align-items:center; gap:8px;"><input type="checkbox" id="alRev" ${s.alertLowReview ? 'checked' : ''} style="width:auto;"> Новый отзыв 1–3★ без ответа</label>
              <label style="display:flex; align-items:center; gap:8px;"><input type="checkbox" id="alPrice" ${s.alertPriceShift ? 'checked' : ''} style="width:auto;"> Изменение цен у отслеживаемых конкурентов</label>
              <label style="display:flex; align-items:center; gap:8px;"><input type="checkbox" id="alHr" ${s.alertHrEvent ? 'checked' : ''} style="width:auto;"> Новый мастер или уход мастера у конкурента</label>
              <label style="display:flex; align-items:center; gap:8px;"><input type="checkbox" id="alFull" ${s.alertFullBooking ? 'checked' : ''} style="width:auto;"> У конкурентов закончились окна на завтра</label>
            ` : `
              <div class="lock-box">
                <div style="font-size:13px; color:var(--text-secondary);">
                  Мгновенные сигналы о плохих отзывах, смене цен, приходе/уходе мастеров и полной записи конкурентов доступны на тарифе <strong>«Горизонт»</strong>.
                </div>
                <button type="button" class="primary sm" onclick="window.__nav('tariffs')">Перейти на «Горизонт» →</button>
              </div>
              <input type="checkbox" id="alRev" hidden>
              <input type="checkbox" id="alPrice" hidden>
              <input type="checkbox" id="alHr" hidden>
              <input type="checkbox" id="alFull" hidden>
            `}
          </div>
        </div>

        <div style="display:flex; justify-content:flex-end; padding-top:6px; border-top:1px solid var(--border);">
          <button type="button" class="primary" id="btnSaveNotifBottom">Сохранить настройки</button>
        </div>
      </div>

      <div class="card">
        <div class="card-head">
          <div>
            <h3>Получатели отчётов (${recs.length} из ${n.recipientsLimit})</h3>
            <div class="muted" style="font-size:12px; margin-top:2px;">Добавление и удаление получателей сохраняется сразу.</div>
          </div>
          ${recs.length >= n.recipientsLimit ? '<button type="button" class="sm primary" id="btnBuyExtraRec">+1 получатель</button>' : ''}
        </div>
        <div class="feed-list">
          ${recs.map(r => `
            <div class="feed-item" style="display:flex; justify-content:space-between; align-items:center; gap:8px;">
              <div>
                <span class="badge">${esc(r.channel)}</span> <strong>${esc(r.recipientRef)}</strong>
                <span class="muted" style="font-size:12px;">${esc(r.label)}</span>
              </div>
              <button type="button" class="sm subtle-danger" data-del-rec="${r.id}">Удалить</button>
            </div>
          `).join('')}
        </div>
        <form id="addRecForm" class="inline-row" style="flex-wrap:wrap;">
          <select id="recChannel" style="width:170px;">
            <option value="TELEGRAM">Telegram</option>
            <option value="MAX" disabled>MAX (в разработке)</option>
            <option value="WHATSAPP" disabled>WhatsApp (в разработке)</option>
          </select>
          <input type="text" id="recRef" placeholder="@username или телефон" style="min-width:180px;">
          <input type="text" id="recLabel" placeholder="Роль (например, Управляющий)" style="min-width:180px;">
          <button type="submit" class="primary">Добавить</button>
        </form>
      </div>
    `;

    const saveNotif = async () => {
      try {
        await api('/api/cabinet/notifications', {
          method: 'PUT',
          body: JSON.stringify({
            reportDayOfWeek: Number(qs('repDay').value),
            reportHour: Number(qs('repHour').value),
            alertLowReview: qs('alRev').checked,
            alertPriceShift: qs('alPrice').checked,
            alertHrEvent: qs('alHr').checked,
            alertFullBooking: qs('alFull').checked,
            channelTelegram: true,
            channelMax: Boolean(s.channelMax),
            channelWhatsapp: Boolean(s.channelWhatsapp),
            maxAccountRef: s.maxAccountRef || '',
            whatsappAccountRef: s.whatsappAccountRef || ''
          })
        });
        clearClientCache();
        showToast('Настройки уведомлений сохранены');
        await renderNotifications();
      } catch (err) { showToast(err.message || 'Не удалось сохранить настройки'); }
    };
    qs('btnSaveNotifTop').addEventListener('click', saveNotif);
    qs('btnSaveNotifBottom').addEventListener('click', saveNotif);

    qs('btnBuyExtraRec')?.addEventListener('click', () => {
      openPayModal({
        title: 'Подключить +1 получателя отчётов',
        summaryHtml: '<strong>Опция «+1 получатель отчётов» — 70 ₽ / месяц</strong><br>Отчёты будут приходить дополнительно вашему управляющему или партнёру.',
        noteText: 'Отключить можно в любой момент.',
        confirmLabel: 'Подключить',
        onConfirm: async () => {
          await api('/api/cabinet/billing/addon', { method: 'POST', body: JSON.stringify({ addonCode: 'extra_recipient' }) });
          clearClientCache();
          showToast('Добавлен +1 получатель!');
          await renderNotifications();
        }
      });
    });

    qs('addRecForm').addEventListener('submit', async (e) => {
      e.preventDefault();
      try {
        await api('/api/cabinet/recipients', {
          method: 'POST',
          body: JSON.stringify({
            channel: qs('recChannel').value,
            recipientRef: qs('recRef').value.trim(),
            label: qs('recLabel').value.trim()
          })
        });
        clearClientCache();
        showToast('Получатель добавлен');
        await renderNotifications();
      } catch (err) { showToast(err.message); }
    });

    mainEl.querySelectorAll('[data-del-rec]').forEach(b => {
      b.addEventListener('click', async () => {
        try {
          await api(`/api/cabinet/recipients/${b.dataset.delRec}`, { method: 'DELETE' });
          clearClientCache();
          showToast('Получатель удалён');
          await renderNotifications();
        } catch (err) { showToast(err.message || 'Не удалось удалить получателя'); }
      });
    });
  }

  // =========================================================================
  // 12. Частые вопросы (плавная анимация раскрытия/скрытия + ссылки + поддержка)
  // =========================================================================
  function bindFaqFallbackAnimations(root) {
    if (!root || prefersReducedMotion()) return;
    if (window.CSS && CSS.supports && CSS.supports('interpolate-size', 'allow-keywords')) return;
    root.querySelectorAll('details.faq-item').forEach(details => {
      const summary = details.querySelector('summary');
      const body = details.querySelector('.faq-body');
      if (!summary || !body) return;
      let anim = null;
      summary.addEventListener('click', (e) => {
        e.preventDefault();
        if (anim) anim.cancel();
        if (details.open) {
          const startH = body.offsetHeight;
          anim = body.animate(
            [{ height: startH + 'px', opacity: 1 }, { height: '0px', opacity: 0 }],
            { duration: 240, easing: 'cubic-bezier(0.22, 1, 0.36, 1)' }
          );
          anim.onfinish = () => { details.open = false; anim = null; };
        } else {
          details.open = true;
          const endH = body.offsetHeight;
          anim = body.animate(
            [{ height: '0px', opacity: 0 }, { height: endH + 'px', opacity: 1 }],
            { duration: 280, easing: 'cubic-bezier(0.22, 1, 0.36, 1)' }
          );
          anim.onfinish = () => { anim = null; };
        }
      });
    });
  }

  async function renderFaq() {
    const faq = await api('/api/cabinet/faq');
    mainEl.innerHTML = `
      <div class="card">
        <section class="stack-sm" aria-label="Частые вопросы">
          ${faq.map((item, idx) => `
            <details class="faq-item" ${idx === 0 ? 'open' : ''}>
              <summary>
                <span>${esc(item.q)}</span>
                <span class="faq-chevron" aria-hidden="true">
                  <svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.1" stroke-linecap="round" stroke-linejoin="round"><polyline points="6 9 12 15 18 9"/></svg>
                </span>
              </summary>
              <div class="faq-body">
                <p>${esc(item.a)}</p>
                ${item.actionSection ? `
                  <div style="margin-top:10px;">
                    <button type="button" class="sm" data-nav-section="${esc(item.actionSection)}">${esc(item.actionLabel || 'Открыть раздел')} →</button>
                  </div>` : ''}
              </div>
            </details>
          `).join('')}
        </section>

        <div class="lock-box" style="margin-top:8px;">
          <div>
            <strong>Не нашли ответ на свой вопрос?</strong>
            <div class="muted" style="font-size:13px;">Напишите нам в Telegram — поможем настроить кабинет, конкурентов и услуги.</div>
          </div>
          <a class="btn-link primary" href="${SUPPORT_TG_URL}" target="_blank" rel="noopener noreferrer">Написать в поддержку (${SUPPORT_TG_HANDLE})</a>
        </div>
      </div>
    `;
    mainEl.querySelectorAll('[data-nav-section]').forEach(b => {
      b.addEventListener('click', () => navigate(b.dataset.navSection));
    });
    bindFaqFallbackAnimations(mainEl);
  }

  // =========================================================================
  // 13. Видео-инструкции (раздел в разработке)
  // =========================================================================
  async function renderVideos() {
    mainEl.innerHTML = `
      <div class="card">
        <div class="empty-state">
          <img src="${esc(urlOf('/assets/pixie/pixie_logo_base.png'))}" alt="Пикси">
          <span class="badge neutral">Раздел в разработке</span>
          <h3>Видео-инструкции скоро появятся</h3>
          <p>Мы записываем короткие видео по настройке конкурентов, сравнению цен и работе с отчётами Пикси. Пока вы можете заглянуть в «Частые вопросы» или написать нам напрямую.</p>
          <div style="display:flex; gap:10px; flex-wrap:wrap; justify-content:center; margin-top:6px;">
            <button type="button" onclick="window.__nav('faq')">Открыть частые вопросы</button>
            <a class="btn-link primary" href="${SUPPORT_TG_URL}" target="_blank" rel="noopener noreferrer">Написать в поддержку (${SUPPORT_TG_HANDLE})</a>
          </div>
        </div>
      </div>
    `;
  }

  // =========================================================================
  // Modals (Pay & Confirm + light-dismiss fallback)
  // =========================================================================
  function openPayModal({ title, summaryHtml, optionsHtml = '', noteText = '', confirmLabel = 'Подключить', onConfirm }) {
    payModalTitle.textContent = title;
    payModalSummary.innerHTML = summaryHtml;
    payModalOptions.innerHTML = optionsHtml;
    payModalOptions.hidden = !optionsHtml;
    if (payModalNote) payModalNote.textContent = noteText || 'После подтверждения опция активируется сразу.';
    payConfirmBtn.textContent = confirmLabel;
    pendingPayAction = onConfirm;
    payModal.showModal();
  }

  function openConfirmModal({ title, bodyHtml, okLabel = 'Подтвердить', okClass = 'primary', hideCancel = false, onOk }) {
    confirmModalTitle.textContent = title;
    confirmModalBody.innerHTML = bodyHtml;
    confirmOkBtn.textContent = okLabel;
    confirmOkBtn.className = okClass;
    confirmCancelBtn.hidden = Boolean(hideCancel);
    pendingConfirmAction = onOk;
    confirmModal.showModal();
  }

  function attachBackdropClose(dlg) {
    if (!dlg) return;
    dlg.addEventListener('click', (e) => {
      if (e.target === dlg) dlg.close();
    });
  }
  [compModal, serviceRowModal, payModal, confirmModal].forEach(attachBackdropClose);

  // --- In-Place Tab Panel Animation & Live Sliding Segmented Subtabs ---
  function triggerPanelAnimation(el) {
    if (!el || prefersReducedMotion()) return;
    el.classList.remove('tab-panel-in');
    void el.offsetWidth;
    el.classList.add('tab-panel-in');
  }

  function moveSubtabSlider(bar, targetBtn, animate = true) {
    if (!bar || !targetBtn) return;
    const tabs = [...bar.querySelectorAll('.subtab')];
    const wrapped = tabs.some(t => Math.abs(t.offsetTop - tabs[0].offsetTop) > 4);
    if (wrapped) {
      bar.classList.remove('has-slider');
      return;
    }
    let slider = bar.querySelector('.subtab-slider');
    if (!slider) {
      slider = document.createElement('span');
      slider.className = 'subtab-slider';
      slider.setAttribute('aria-hidden', 'true');
      bar.prepend(slider);
    }
    bar.classList.add('has-slider');
    const targetLeft = targetBtn.offsetLeft;
    const targetWidth = targetBtn.offsetWidth;

    if (!animate || prefersReducedMotion()) {
      slider.style.transition = 'none';
      slider.style.width = targetWidth + 'px';
      slider.style.transform = `translate3d(${targetLeft}px, 0, 0)`;
      slider.classList.add('ready');
      void slider.offsetWidth;
      slider.style.transition = '';
    } else {
      slider.style.width = targetWidth + 'px';
      slider.style.transform = `translate3d(${targetLeft}px, 0, 0)`;
      slider.classList.add('ready');
    }
  }

  function initSubtabSliders(root, animate = false) {
    if (!root) return;
    root.querySelectorAll('.subtabs').forEach(bar => {
      const active = bar.querySelector('.subtab.active');
      if (active) moveSubtabSlider(bar, active, animate);
    });
  }

  // --- Floating Inset Sidebar: Collapse/Expand (Cmd+B), Active Pill Glide & Rail Tooltips ---
  function isDesktopRailCollapsed() {
    return document.documentElement.classList.contains('sb-collapsed') && window.innerWidth >= 1024;
  }

  function hideRailTooltip() {
    if (!sbRailTooltip) return;
    sbRailTooltip.classList.remove('visible');
    sbRailTooltip.setAttribute('aria-hidden', 'true');
  }

  function showRailTooltipFor(el) {
    if (!sbRailTooltip || !el || !isDesktopRailCollapsed()) return;
    const text = el.dataset.railTip;
    if (!text) return;
    const rect = el.getBoundingClientRect();
    sbRailTooltip.textContent = text;
    sbRailTooltip.style.left = (rect.right + 12) + 'px';
    sbRailTooltip.style.top = (rect.top + rect.height / 2) + 'px';
    sbRailTooltip.classList.add('visible');
    sbRailTooltip.setAttribute('aria-hidden', 'false');
  }

  function positionActiveNavPill(instant = false) {
    if (!sbNavEl || !sbActivePill) return;
    const active = sbNavEl.querySelector('.nav-item.active');
    if (!active) {
      sbActivePill.classList.remove('ready');
      return;
    }
    const navRect = sbNavEl.getBoundingClientRect();
    const itemRect = active.getBoundingClientRect();
    if (itemRect.height <= 0) return;
    const top = itemRect.top - navRect.top;
    if (instant || prefersReducedMotion()) {
      sbActivePill.style.transition = 'none';
      sbActivePill.style.height = itemRect.height + 'px';
      sbActivePill.style.transform = `translate3d(0, ${top.toFixed(1)}px, 0)`;
      sbActivePill.classList.add('ready');
      void sbActivePill.offsetWidth;
      sbActivePill.style.transition = '';
    } else {
      sbActivePill.style.height = itemRect.height + 'px';
      sbActivePill.style.transform = `translate3d(0, ${top.toFixed(1)}px, 0)`;
      sbActivePill.classList.add('ready');
    }
  }

  function syncCollapseButtonA11y() {
    if (!sbCollapseBtn) return;
    const collapsed = document.documentElement.classList.contains('sb-collapsed');
    sbCollapseBtn.setAttribute('aria-expanded', String(!collapsed));
    sbCollapseBtn.setAttribute('aria-label', collapsed ? 'Раскрыть боковую панель' : 'Свернуть боковую панель');
    sbCollapseBtn.title = collapsed ? 'Раскрыть панель (Ctrl+B)' : 'Свернуть панель (Ctrl+B)';
  }
  syncCollapseButtonA11y();

  function setSidebarCollapsed(collapsed, persist = true) {
    hideRailTooltip();
    document.documentElement.classList.toggle('sb-collapsed', Boolean(collapsed));
    syncCollapseButtonA11y();
    if (persist) {
      try { localStorage.setItem('pixie-sidebar-collapsed', collapsed ? '1' : '0'); } catch (_) {}
    }
    // Keep active pill aligned during & after 280ms width transition
    requestAnimationFrame(() => positionActiveNavPill(false));
    setTimeout(() => positionActiveNavPill(true), 300);
  }

  sbCollapseBtn?.addEventListener('click', () => {
    setSidebarCollapsed(!document.documentElement.classList.contains('sb-collapsed'), true);
  });
  sbSalonMiniBtn?.addEventListener('click', () => setSidebarCollapsed(false, true));

  // Collapsed Mini-Rail floating tooltips
  if (sidebarEl) {
    sidebarEl.querySelectorAll('[data-rail-tip]').forEach(el => {
      el.addEventListener('mouseenter', () => showRailTooltipFor(el));
      el.addEventListener('focus', () => showRailTooltipFor(el));
      el.addEventListener('mouseleave', hideRailTooltip);
      el.addEventListener('blur', hideRailTooltip);
    });
    sidebarEl.addEventListener('scroll', hideRailTooltip, { passive: true });
  }

  // Mobile Sidebar Drawer (< 1024px)
  function closeDrawer() {
    if (sidebarEl) sidebarEl.classList.remove('drawer-open');
    if (sbBackdrop) sbBackdrop.classList.remove('open');
    hideRailTooltip();
  }
  function openDrawer() {
    if (sidebarEl) {
      sidebarEl.scrollTop = 0;
      sidebarEl.classList.add('drawer-open');
    }
    if (sbBackdrop) sbBackdrop.classList.add('open');
    requestAnimationFrame(() => positionActiveNavPill(true));
  }
  mobileMenuBtn?.addEventListener('click', openDrawer);
  sbCloseBtn?.addEventListener('click', closeDrawer);
  sbBackdrop?.addEventListener('click', closeDrawer);

  document.addEventListener('keydown', (e) => {
    if (e.key === 'Escape' && sidebarEl && sidebarEl.classList.contains('drawer-open')) {
      closeDrawer();
      return;
    }
    // Cmd+B / Ctrl+B toggles sidebar on desktop
    if ((e.metaKey || e.ctrlKey) && !e.shiftKey && !e.altKey && e.key.toLowerCase() === 'b') {
      const tag = (document.activeElement && document.activeElement.tagName) || '';
      if (tag === 'INPUT' || tag === 'TEXTAREA' || tag === 'SELECT') return;
      if (window.innerWidth >= 1024) {
        e.preventDefault();
        setSidebarCollapsed(!document.documentElement.classList.contains('sb-collapsed'), true);
      }
    }
  });

  window.addEventListener('resize', () => {
    hideRailTooltip();
    positionActiveNavPill(true);
    initSubtabSliders(mainEl, false);
  });

  // --- Dual-Theme & Extensible Palette Controller ---
  function rerenderActiveCharts() {
    if (currentSection === 'summary' && lastSummaryData) {
      const host = qs('summaryChartHost');
      if (host) {
        host.innerHTML = renderLoadChartSvg(lastSummaryData.loadChartSeries);
        bindChartTooltips(host);
      }
    }
  }

  function applyTheme(mode, persist = true) {
    const next = mode === 'dark' ? 'dark' : 'light';
    document.documentElement.dataset.theme = next;
    const meta = document.querySelector('meta[name="color-scheme"]');
    if (meta) meta.content = next;
    if (themeToggleBtn) {
      themeToggleBtn.setAttribute('aria-checked', String(next === 'dark'));
    }
    if (persist) {
      try { localStorage.setItem('pixie-theme', next); } catch (_) {}
    }
    requestAnimationFrame(rerenderActiveCharts);
  }

  function applyPalette(paletteName, persist = true) {
    const pal = (paletteName && String(paletteName).trim()) || 'indigo-mint';
    document.documentElement.dataset.palette = pal;
    if (persist) {
      try { localStorage.setItem('pixie-palette', pal); } catch (_) {}
    }
    requestAnimationFrame(rerenderActiveCharts);
  }

  window.PixieTheme = {
    getTheme: () => (document.documentElement.dataset.theme === 'dark' ? 'dark' : 'light'),
    setTheme: (mode) => applyTheme(mode, true),
    getPalette: () => document.documentElement.dataset.palette || 'indigo-mint',
    setPalette: (name) => applyPalette(name, true),
    toggleSidebar: () => setSidebarCollapsed(!document.documentElement.classList.contains('sb-collapsed'), true)
  };

  if (themeToggleBtn) {
    themeToggleBtn.setAttribute('aria-checked', String(document.documentElement.dataset.theme === 'dark'));
  }
  window.addEventListener('storage', (e) => {
    if (e.key === 'pixie-theme' && (e.newValue === 'light' || e.newValue === 'dark')) {
      applyTheme(e.newValue, false);
    } else if (e.key === 'pixie-palette' && e.newValue) {
      applyPalette(e.newValue, false);
    } else if (e.key === 'pixie-sidebar-collapsed') {
      setSidebarCollapsed(e.newValue === '1', false);
    }
  });

  function renderSectionSkeleton(section) {
    if (section === 'summary') {
      return `
        <div class="bento-hero-grid">
          <div class="skeleton-block" style="height:190px;"></div>
          <div class="skeleton-block" style="height:190px;"></div>
        </div>
        <div class="kpi-row-3">
          <div class="skeleton-block" style="height:112px;"></div>
          <div class="skeleton-block" style="height:112px;"></div>
          <div class="skeleton-block" style="height:112px;"></div>
        </div>
        <div class="bento-main-grid">
          <div class="skeleton-block" style="height:310px;"></div>
          <div class="skeleton-block" style="height:310px;"></div>
        </div>`;
    }
    return `
      <div class="skeleton-block" style="height:86px;"></div>
      <div class="skeleton-block" style="height:320px;"></div>`;
  }

  const SECTION_CACHE_KEYS = {
    summary: '/api/cabinet/summary',
    load: '/api/cabinet/load',
    reports: '/api/cabinet/reports',
    competitors: '/api/cabinet/competitors',
    pricing: '/api/cabinet/pricing',
    team: '/api/cabinet/team-reviews?unansweredOnly=false',
    reviews: '/api/cabinet/team-reviews?unansweredOnly=false',
    tariffs: '/api/cabinet/billing',
    addons: '/api/cabinet/billing',
    history: '/api/cabinet/billing',
    notifications: '/api/cabinet/notifications',
    faq: '/api/cabinet/faq'
  };

  // --- Navigation ---
  let hasInitialNavRendered = false;
  let navSeq = 0;
  async function navigate(section) {
    if (!section) return;
    const mySeq = ++navSeq;
    closeDrawer();
    currentSection = section;
    pageTitleEl.textContent = SECTION_TITLES[section] || 'Кабинет';
    document.querySelectorAll('.nav-item[data-section]').forEach(b => {
      b.classList.toggle('active', b.dataset.section === section);
    });
    positionActiveNavPill(!hasInitialNavRendered);
    hasInitialNavRendered = true;
    if (mainScrollEl) mainScrollEl.scrollTop = 0;

    const loaders = {
      summary: renderSummary,
      load: renderLoad,
      reports: renderReports,
      competitors: renderCompetitors,
      pricing: renderPricing,
      team: renderTeam,
      reviews: renderReviews,
      tariffs: renderTariffs,
      addons: renderAddons,
      history: renderHistory,
      notifications: renderNotifications,
      faq: renderFaq,
      videos: renderVideos
    };
    const cacheKey = SECTION_CACHE_KEYS[section];
    if (cacheKey && !clientCache.has(cacheKey)) {
      mainEl.classList.remove('stagger-in');
      mainEl.innerHTML = renderSectionSkeleton(section);
    }
    try {
      const fn = loaders[section] || renderSummary;
      await fn();
      if (mySeq !== navSeq) return;
      initSubtabSliders(mainEl, false);
      mainEl.classList.remove('stagger-in');
      void mainEl.offsetWidth;
      mainEl.classList.add('stagger-in');
    } catch (e) {
      if (mySeq !== navSeq) return;
      mainEl.innerHTML = `<div class="alert-error">${esc(e.message)}</div>`;
    }
  }
  window.__nav = navigate;

  // --- Global Events ---
  document.querySelectorAll('.nav-item[data-section]').forEach(b => {
    b.addEventListener('click', () => navigate(b.dataset.section));
  });
  sbTariffCard.addEventListener('click', () => navigate('tariffs'));
  sbTariffCard.addEventListener('keydown', (e) => {
    if (e.key === 'Enter' || e.key === ' ') { e.preventDefault(); navigate('tariffs'); }
  });
  topNotifBtn?.addEventListener('click', () => navigate('notifications'));

  themeToggleBtn?.addEventListener('click', () => {
    const cur = document.documentElement.dataset.theme === 'dark' ? 'dark' : 'light';
    applyTheme(cur === 'dark' ? 'light' : 'dark', true);
  });

  qs('logoutBtn').addEventListener('click', async () => {
    await fetch(urlOf('/api/cabinet/auth/logout'), { method: 'POST' });
    window.location.href = urlOf('/login');
  });

  // Competitor Modal handlers
  qs('compModalClose').addEventListener('click', () => compModal.close());
  let searchDebounce = null;
  compSearchInput.addEventListener('input', () => {
    clearTimeout(searchDebounce);
    const q = compSearchInput.value.trim();
    if (q.length < 2) { compSearchResults.innerHTML = ''; return; }
    searchDebounce = setTimeout(async () => {
      try {
        const res = await api('/api/cabinet/competitors/search?q=' + encodeURIComponent(q), { noCache: true });
        compSearchResults.innerHTML = res.length
          ? res.map(c => renderCompOptionRow(c)).join('')
          : '<div class="muted" style="font-size:12.5px;">Ничего не найдено по запросу.</div>';
      } catch (e) {
        compSearchResults.innerHTML = `<div class="alert-error">${esc(e.message)}</div>`;
      }
    }, 280);
  });

  compModal.addEventListener('click', async (e) => {
    const btn = e.target.closest('[data-pick-comp]');
    if (!btn) return;
    const newId = Number(btn.dataset.pickComp);
    btn.disabled = true;
    try {
      if (compModalMode === 'replace' && compReplaceOldId) {
        await api(`/api/cabinet/competitors/${compReplaceOldId}/replace`, {
          method: 'POST',
          body: JSON.stringify({ newCompanyId: newId })
        });
        showToast('Конкурент заменён');
      } else {
        await api('/api/cabinet/competitors', {
          method: 'POST',
          body: JSON.stringify({ companyId: newId })
        });
        showToast('Конкурент добавлен');
      }
      lastRemovedCompetitor = null;
      clearClientCache();
      compModal.close();
      await renderCompetitors();
    } catch (err) {
      showToast(err.message);
      btn.disabled = false;
    }
  });

  // Service Row Modal handlers
  qs('serviceRowModalClose').addEventListener('click', () => serviceRowModal.close());
  qs('serviceRowCancelBtn').addEventListener('click', () => serviceRowModal.close());
  serviceRowSaveBtn.addEventListener('click', async () => {
    const ownSel = qs('modalOwnServiceSel');
    const ownServiceId = ownSel ? Number(ownSel.value) : 0;
    if (!ownServiceId) { showToast('Выберите услугу вашего салона'); return; }
    const competitorPairs = {};
    serviceRowPairs.querySelectorAll('.modal-comp-sel').forEach(sel => {
      const cid = Number(sel.dataset.compId);
      const val = sel.value ? Number(sel.value) : null;
      if (val) competitorPairs[cid] = val;
    });
    serviceRowSaveBtn.disabled = true;
    try {
      await api('/api/cabinet/pricing/rows', {
        method: 'POST',
        body: JSON.stringify({ ownServiceId, competitorPairs })
      });
      clearClientCache();
      serviceRowModal.close();
      showToast('Услуга сохранена в сравнении');
      await renderPricing();
    } catch (err) {
      showToast(err.message);
    } finally {
      serviceRowSaveBtn.disabled = false;
    }
  });

  // Payment Modal handlers
  qs('payModalClose').addEventListener('click', () => payModal.close());
  qs('payCancelBtn').addEventListener('click', () => payModal.close());
  payConfirmBtn.addEventListener('click', async () => {
    if (!pendingPayAction) return;
    payConfirmBtn.disabled = true;
    try {
      await pendingPayAction();
      payModal.close();
    } catch (e) {
      showToast(e.message);
    } finally {
      payConfirmBtn.disabled = false;
    }
  });

  // Confirm Modal handlers
  qs('confirmModalClose').addEventListener('click', () => confirmModal.close());
  confirmCancelBtn.addEventListener('click', () => confirmModal.close());
  confirmOkBtn.addEventListener('click', async () => {
    if (!pendingConfirmAction) { confirmModal.close(); return; }
    confirmOkBtn.disabled = true;
    try {
      await pendingConfirmAction();
      confirmModal.close();
    } catch (e) {
      showToast(e.message);
    } finally {
      confirmOkBtn.disabled = false;
    }
  });

  // --- Boot ---
  async function boot() {
    try {
      const me = await api('/api/cabinet/me', { noCache: true });
      const p = me.principal;
      const label = p.telegramUsername ? '@' + p.telegramUsername : (p.displayName || 'Владелец');
      userBadge.textContent = label;
      if (userAvatarDot) {
        const clean = (p.displayName || p.telegramUsername || 'П').replace(/^@/, '').trim();
        userAvatarDot.textContent = (clean[0] || 'П').toUpperCase();
      }
      if (me.devLoginEnabled && Array.isArray(me.showcaseSalons) && me.showcaseSalons.length > 1) {
        sbSalonSwitcher.hidden = false;
        sbSalonSwitcher.innerHTML = me.showcaseSalons.map(s =>
          `<option value="${s.companyId}" ${s.companyId === p.companyId ? 'selected' : ''}>${esc(s.name)}</option>`
        ).join('');
        sbSalonSwitcher.addEventListener('change', async () => {
          clearClientCache();
          await api('/api/cabinet/auth/dev-login', {
            method: 'POST',
            body: JSON.stringify({ companyId: Number(sbSalonSwitcher.value) })
          });
          window.location.reload();
        });
      }
      await navigate('summary');
      prefetchSections();
    } catch (_) {
      window.location.href = urlOf('/login');
    }
  }

  boot();
})();
