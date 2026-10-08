/* UrbanPulse AI demo UI. Plain JS, no build step; talks to the same-origin API. */
(function () {
  'use strict';

  var CATEGORIES = ['POTHOLE', 'GARBAGE', 'WATER_LEAKAGE', 'STREETLIGHT', 'DRAINAGE', 'ILLEGAL_CONSTRUCTION'];
  var STATUSES = ['RECEIVED', 'ASSIGNED', 'IN_PROGRESS', 'RESOLVED'];
  // Mirrors the backend lifecycle (Status.allowedNext); the server still enforces it.
  var NEXT = {
    RECEIVED: ['ASSIGNED'],
    ASSIGNED: ['IN_PROGRESS'],
    IN_PROGRESS: ['RESOLVED', 'ASSIGNED'],
    RESOLVED: ['IN_PROGRESS']
  };
  var NEXT_LABEL = { ASSIGNED: 'Assign', IN_PROGRESS: 'Start work', RESOLVED: 'Mark resolved' };
  var STATUS_COLOR = { RECEIVED: '#e8710a', ASSIGNED: '#1f6feb', IN_PROGRESS: '#7b3fe4', RESOLVED: '#1b8a4b' };
  var CLUSTER_RADIUS_M = 150;

  var $ = function (id) { return document.getElementById(id); };
  var state = { complaints: [], overdueIds: {}, clusters: [], picked: null, firstFit: true };

  function esc(s) {
    return String(s == null ? '' : s).replace(/[&<>"']/g, function (c) {
      return { '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c];
    });
  }
  function pretty(s) {
    return String(s).toLowerCase().replace(/_/g, ' ').replace(/^\w/, function (c) { return c.toUpperCase(); });
  }

  /* ---------- API ---------- */
  function call(path, options) {
    options = options || {};
    if (options.body && typeof options.body !== 'string') {
      options.body = JSON.stringify(options.body);
      options.headers = { 'Content-Type': 'application/json' };
    }
    return fetch(path, options).then(function (res) {
      return res.text().then(function (text) {
        var data = null;
        try { data = text ? JSON.parse(text) : null; } catch (e) { /* non-JSON body */ }
        return { ok: res.ok, status: res.status, data: data };
      });
    });
  }
  function errorText(res) {
    if (res.data && res.data.fieldErrors) {
      return Object.keys(res.data.fieldErrors).map(function (k) { return res.data.fieldErrors[k]; }).join('; ');
    }
    if (res.data && res.data.message) { return res.data.message; }
    return 'Request failed (' + res.status + ')';
  }

  /* ---------- map ---------- */
  var map = L.map('map').setView([30.345, 76.385], 13);
  L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', {
    maxZoom: 19,
    attribution: '&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a> contributors'
  }).addTo(map);
  var markerLayer = L.layerGroup().addTo(map);
  var clusterLayer = L.layerGroup().addTo(map);
  var pickMarker = null;
  var markersById = {};

  map.on('click', function (e) {
    state.picked = { lat: e.latlng.lat, lon: e.latlng.lng };
    if (pickMarker) { pickMarker.setLatLng(e.latlng); }
    else {
      pickMarker = L.marker(e.latlng, { title: 'New complaint location', keyboard: false }).addTo(map);
    }
    var loc = $('loc');
    loc.textContent = state.picked.lat.toFixed(5) + ', ' + state.picked.lon.toFixed(5);
    loc.classList.add('set');
    updateSubmit();
  });

  /* ---------- time / SLA text ---------- */
  function duration(ms) {
    var m = Math.round(Math.abs(ms) / 60000);
    if (m < 60) { return m + 'm'; }
    var h = Math.round(m / 60);
    if (h < 48) { return h + 'h'; }
    return Math.round(h / 24) + 'd';
  }
  function slaInfo(c) {
    if (!c.slaDeadline) { return { text: '', cls: '' }; }
    var deadline = Date.parse(c.slaDeadline);
    if (c.status === 'RESOLVED') {
      var late = c.resolvedAt && Date.parse(c.resolvedAt) > deadline;
      return late ? { text: 'Resolved late', cls: 'late' } : { text: 'Resolved within SLA', cls: 'ok' };
    }
    var left = deadline - Date.now();
    return left < 0
      ? { text: 'Overdue by ' + duration(left), cls: 'late' }
      : { text: 'Due in ' + duration(left), cls: '' };
  }

  /* ---------- rendering ---------- */
  function renderStats(s) {
    var open = s.total - s.resolved;
    var rate = s.slaComplianceRate == null ? '–' : Math.round(s.slaComplianceRate * 100) + '%';
    var cards = [
      { n: s.total, l: 'Total complaints', cls: '' },
      { n: open, l: 'Open', cls: '' },
      { n: s.overdue, l: 'Overdue (SLA breached)', cls: s.overdue > 0 ? 'bad' : '' },
      { n: s.escalated, l: 'Escalated to supervisor', cls: s.escalated > 0 ? 'bad' : '' },
      { n: s.resolved, l: 'Resolved', cls: '' },
      { n: rate, l: 'Resolved within SLA', cls: s.slaComplianceRate != null && s.slaComplianceRate >= 0.8 ? 'good' : '' }
    ];
    $('stats').innerHTML = cards.map(function (c) {
      return '<div class="stat ' + c.cls + '"><div class="n">' + esc(c.n) + '</div><div class="l">' + esc(c.l) + '</div></div>';
    }).join('');
  }

  function popupHtml(c) {
    var sla = slaInfo(c);
    return '<b>' + esc(pretty(c.category)) + '</b> · ' + esc(pretty(c.status)) + '<br>' +
      esc(c.description) + '<br><small>' + esc(c.department) + (sla.text ? ' · ' + esc(sla.text) : '') + '</small>';
  }

  function renderMap() {
    markerLayer.clearLayers();
    clusterLayer.clearLayers();
    markersById = {};
    var bounds = [];
    state.complaints.forEach(function (c) {
      var overdue = !!state.overdueIds[c.id];
      var m = L.circleMarker([c.latitude, c.longitude], {
        radius: 9,
        color: overdue ? '#c62828' : '#ffffff',
        weight: overdue ? 3 : 1.5,
        fillColor: STATUS_COLOR[c.status],
        fillOpacity: 0.95
      }).bindPopup(popupHtml(c));
      m.addTo(markerLayer);
      markersById[c.id] = m;
      bounds.push([c.latitude, c.longitude]);
    });
    state.clusters.forEach(function (cl) {
      L.circle([cl.centerLatitude, cl.centerLongitude], {
        radius: CLUSTER_RADIUS_M, color: '#8e44ad', weight: 2, dashArray: '6 6', fill: false
      }).bindTooltip(cl.count + ' duplicate reports (' + pretty(cl.category) + ')').addTo(clusterLayer);
    });
    if (state.firstFit && bounds.length) {
      map.fitBounds(bounds, { padding: [40, 40], maxZoom: 15 });
      state.firstFit = false;
    }
  }

  function renderList() {
    var ul = $('list');
    $('count').textContent = '(' + state.complaints.length + ')';
    if (!state.complaints.length) {
      ul.innerHTML = '<li class="empty">No complaints match.</li>';
      return;
    }
    ul.innerHTML = state.complaints.map(function (c) {
      var sla = slaInfo(c);
      var buttons = (NEXT[c.status] || []).map(function (next) {
        return '<button type="button" data-id="' + c.id + '" data-status="' + next + '">' +
          esc(c.status === 'RESOLVED' ? 'Reopen' : (c.status === 'IN_PROGRESS' && next === 'ASSIGNED' ? 'Reassign' : NEXT_LABEL[next])) + '</button>';
      }).join('');
      var dup = state.clusters.some(function (cl) { return cl.complaintIds.indexOf(c.id) >= 0; });
      return '<li class="item" tabindex="0" data-id="' + c.id + '">' +
        '<div class="row"><span class="badge b-' + esc(c.status) + '">' + esc(pretty(c.status)) + '</span>' +
        '<span class="cat">' + esc(pretty(c.category)) + (dup ? ' · duplicate group' : '') + '</span>' +
        (sla.text ? '<span class="sla ' + sla.cls + '">' + esc(sla.text) + '</span>' : '') +
        (c.escalatedTo && c.status !== 'RESOLVED' ? '<span class="tag">Escalated: ' + esc(c.escalatedTo) + '</span>' : '') + '</div>' +
        '<div class="desc">' + esc(c.description) + '</div>' +
        '<div class="meta">' + esc(c.department) + (c.categoryConfidence != null ? ' · auto-categorised (' + Math.round(c.categoryConfidence * 100) + '%)' : '') + '</div>' +
        '<div class="actions">' + buttons +
        '<button type="button" data-history="' + c.id + '">History</button></div>' +
        '<div class="trail" id="trail-' + c.id + '" hidden></div></li>';
    }).join('');
  }

  /* ---------- data loading ---------- */
  function refresh() {
    var qs = [];
    if ($('fStatus').value) { qs.push('status=' + encodeURIComponent($('fStatus').value)); }
    if ($('fCategory').value) { qs.push('category=' + encodeURIComponent($('fCategory').value)); }
    return Promise.all([
      call('/api/complaints' + (qs.length ? '?' + qs.join('&') : '')),
      call('/api/complaints/stats'),
      call('/api/complaints/clusters?radiusMeters=' + CLUSTER_RADIUS_M),
      call('/api/complaints/overdue')
    ]).then(function (r) {
      if (!r[0].ok) { throw new Error(errorText(r[0])); }
      state.complaints = r[0].data || [];
      state.clusters = r[2].ok ? r[2].data : [];
      state.overdueIds = {};
      (r[3].ok ? r[3].data : []).forEach(function (c) { state.overdueIds[c.id] = true; });
      if (r[1].ok) { renderStats(r[1].data); }
      renderList();
      renderMap();
    }).catch(function (e) {
      toast('Could not load data: ' + e.message);
    });
  }
  var refreshTimer = null;
  function refreshSoon() {
    clearTimeout(refreshTimer);
    refreshTimer = setTimeout(refresh, 150);
  }

  /* ---------- form ---------- */
  function updateSubmit() {
    $('submit').disabled = !(state.picked && $('description').value.trim());
  }

  var classifyTimer = null;
  var classifySeq = 0;
  function classifyPreview() {
    var text = $('description').value.trim();
    var hint = $('hint');
    if (!text) { hint.textContent = ''; return; }
    var seq = ++classifySeq;
    call('/api/classify', { method: 'POST', body: { description: text } }).then(function (res) {
      if (seq !== classifySeq) { return; } // a newer keystroke superseded this response
      if (!res.ok) { hint.textContent = ''; return; }
      var d = res.data;
      var pct = Math.round(d.confidence * 100);
      hint.innerHTML = d.confident
        ? 'Looks like <b>' + esc(pretty(d.category)) + '</b> (' + pct + '%) → ' + esc(d.department)
        : 'Not sure what this is (best guess ' + esc(pretty(d.category)) + ', ' + pct + '%). Please pick a category.';
    });
  }

  $('description').addEventListener('input', function () {
    updateSubmit();
    clearTimeout(classifyTimer);
    classifyTimer = setTimeout(classifyPreview, 350);
  });

  $('form').addEventListener('submit', function (ev) {
    ev.preventDefault();
    var msg = $('formMsg');
    msg.className = 'msg';
    msg.textContent = '';
    $('guidance').hidden = true;
    var body = {
      description: $('description').value.trim(),
      latitude: state.picked.lat,
      longitude: state.picked.lon
    };
    if ($('category').value) { body.category = $('category').value; }
    $('submit').disabled = true;
    call('/api/complaints', { method: 'POST', body: body }).then(function (res) {
      if (res.ok) {
        var c = res.data;
        msg.className = 'msg ok';
        msg.textContent = 'Filed as ' + pretty(c.category) + ' → ' + c.department + '. Deadline: ' + new Date(c.slaDeadline).toLocaleString() + '.';
        $('description').value = '';
        $('hint').textContent = '';
        $('category').value = '';
        refresh();
        showGuidance(c.id);
      } else {
        msg.className = 'msg err';
        msg.textContent = errorText(res);
      }
      updateSubmit();
    });
  });

  /* ---------- list interactions ---------- */
  $('list').addEventListener('click', function (ev) {
    var hbtn = ev.target.closest('button[data-history]');
    if (hbtn) {
      ev.stopPropagation();
      toggleHistory(hbtn.getAttribute('data-history'));
      return;
    }
    var btn = ev.target.closest('button[data-status]');
    if (btn) {
      ev.stopPropagation();
      btn.disabled = true;
      call('/api/complaints/' + btn.getAttribute('data-id') + '/status', {
        method: 'PATCH', body: { status: btn.getAttribute('data-status') }
      }).then(function (res) {
        if (!res.ok) { toast(errorText(res)); }
        refresh();
      });
      return;
    }
    focusComplaint(ev.target.closest('.item'));
  });
  $('list').addEventListener('keydown', function (ev) {
    if ((ev.key === 'Enter' || ev.key === ' ') && ev.target.classList.contains('item')) {
      ev.preventDefault();
      focusComplaint(ev.target);
    }
  });
  function toggleHistory(id) {
    var box = $('trail-' + id);
    if (!box) { return; }
    if (!box.hidden) { box.hidden = true; return; }
    call('/api/complaints/' + id + '/history').then(function (res) {
      if (!res.ok) { toast(errorText(res)); return; }
      box.innerHTML = '<ol>' + res.data.map(function (h) {
        return '<li>' + esc(h.fromStatus ? pretty(h.fromStatus) + ' → ' : 'Filed as ') + esc(pretty(h.toStatus)) +
          ' · ' + esc(new Date(h.changedAt).toLocaleString()) + (h.changedBy ? ' · by ' + esc(h.changedBy) : '') + '</li>';
      }).join('') + '</ol>';
      box.hidden = false;
    });
  }

  function showGuidance(id) {
    var box = $('guidance');
    call('/api/complaints/' + id + '/guidance').then(function (res) {
      if (!res.ok) { box.hidden = true; return; }
      var g = res.data;
      box.innerHTML = '<h3>Your next steps (tracking id ' + esc(g.trackingId) + ')</h3>' +
        '<p><b>Office to visit:</b> ' + esc(g.office.name) + ', ' + esc(g.office.address) + ' (' + esc(g.office.hours) + ')</p>' +
        '<p><b>What to say:</b></p><blockquote>' + esc(g.script) + '</blockquote>' +
        '<p><b>What to bring:</b></p><ul>' + g.checklist.map(function (item) { return '<li>' + esc(item) + '</li>'; }).join('') + '</ul>' +
        (g.sampleData && g.note ? '<div class="note">' + esc(g.note) + '</div>' : '');
      box.hidden = false;
    });
  }

  $('runSla').addEventListener('click', function () {
    call('/api/complaints/escalate-overdue', { method: 'POST' }).then(function (res) {
      toast(res.ok ? 'SLA check: ' + res.data.escalated + ' complaint(s) escalated' : errorText(res));
      refresh();
    });
  });

  function focusComplaint(li) {
    if (!li) { return; }
    var id = Number(li.getAttribute('data-id'));
    var c = state.complaints.filter(function (x) { return x.id === id; })[0];
    if (!c) { return; }
    map.flyTo([c.latitude, c.longitude], Math.max(map.getZoom(), 16), { duration: 0.6 });
    if (markersById[id]) { markersById[id].openPopup(); }
  }

  /* ---------- setup: selects, legend, filters ---------- */
  function fillSelect(el, values) {
    values.forEach(function (v) {
      var o = document.createElement('option');
      o.value = v;
      o.textContent = pretty(v);
      el.appendChild(o);
    });
  }
  fillSelect($('category'), CATEGORIES);
  fillSelect($('fCategory'), CATEGORIES);
  fillSelect($('fStatus'), STATUSES);
  $('fStatus').addEventListener('change', refresh);
  $('fCategory').addEventListener('change', refresh);

  $('legend').innerHTML = STATUSES.map(function (s) {
    return '<span><i style="background:' + STATUS_COLOR[s] + '"></i>' + esc(pretty(s)) + '</span>';
  }).join('') + '<span><i class="ring"></i>Overdue</span><span><i class="cluster"></i>Duplicate group</span>';

  /* ---------- toast ---------- */
  var toastTimer = null;
  function toast(text) {
    var t = $('toast');
    t.textContent = text;
    t.classList.add('show');
    clearTimeout(toastTimer);
    toastTimer = setTimeout(function () { t.classList.remove('show'); }, 3500);
  }

  /* ---------- live updates (STOMP over WebSocket) ---------- */
  function setLive(on, text) {
    $('live').classList.toggle('on', on);
    $('liveText').textContent = text;
  }
  if (window.StompJs) {
    var client = new StompJs.Client({
      brokerURL: (location.protocol === 'https:' ? 'wss://' : 'ws://') + location.host + '/ws',
      reconnectDelay: 3000
    });
    client.onConnect = function () {
      setLive(true, 'live');
      refresh(); // catch up on anything missed while disconnected
      client.subscribe('/topic/complaints', function (frame) {
        var ev = JSON.parse(frame.body);
        var c = ev.complaint;
        toast(ev.type === 'CREATED'
          ? 'New complaint: ' + pretty(c.category)
          : ev.type === 'ESCALATED'
            ? 'Complaint #' + c.id + ' escalated: ' + c.escalatedTo
            : 'Complaint #' + c.id + ' is now ' + pretty(c.status));
        refreshSoon();
      });
    };
    client.onWebSocketClose = function () { setLive(false, 'reconnecting…'); };
    client.activate();
  } else {
    setLive(false, 'live updates unavailable');
  }

  refresh();
  // Keep "due in / overdue by" text fresh without hitting the server.
  setInterval(function () { renderList(); }, 60000);
})();
