(() => {
  'use strict';

  const state = {
    allItems: [],
    filtered: [],
    folders: [],
    selectedFolder: '',
    clientIp: '',
    isolatedByIp: false,
    serverName: 'Main Hub',
    freeSpaceBytes: 0,
    filter: 'all',
    sort: 'newest', // newest | oldest | largest
    search: '',
    gridIndex: 1, // 0=compact, 1=normal, 2=large
    selectMode: false,
    selected: new Set(),
    viewerIndex: -1,
    rotation: 0,
    zoomed: false,
    uploading: false,
    pendingConfirm: null,
    folderModalMode: 'create' // create | rename
  };

  const GRID_SIZES = ['108px', '148px', '210px'];
  const SORT_LABELS = { newest: 'Newest', oldest: 'Oldest', largest: 'Largest' };
  const SORT_ORDER = ['newest', 'oldest', 'largest'];

  const $ = (id) => document.getElementById(id);

  const els = {
    statusDot: $('serverStatus').querySelector('.dot'),
    statusText: $('serverStatusText'),
    vaultMeta: $('vaultMeta'),
    gallery: $('gallery'),
    uploadBtn: $('uploadBtn'),
    fileInput: $('fileInput'),
    searchToggleBtn: $('searchToggleBtn'),
    searchBar: $('searchBar'),
    searchInput: $('searchInput'),
    clearSearchBtn: $('clearSearchBtn'),
    sortBtn: $('sortBtn'),
    selectModeBtn: $('selectModeBtn'),
    gridBtn: $('gridBtn'),
    refreshBtn: $('refreshBtn'),
    folderChips: $('folderChips'),
    newFolderBtn: $('newFolderBtn'),
    renameFolderBtn: $('renameFolderBtn'),
    deleteFolderBtn: $('deleteFolderBtn'),
    folderModal: $('folderModal'),
    folderModalTitle: $('folderModalTitle'),
    folderNameInput: $('folderNameInput'),
    folderCancelBtn: $('folderCancelBtn'),
    folderSaveBtn: $('folderSaveBtn'),
    iosTip: $('iosTip'),
    dismissIosTip: $('dismissIosTip'),
    uploadPanel: $('uploadPanel'),
    uploadTitle: $('uploadTitle'),
    uploadCounter: $('uploadCounter'),
    uploadProgressFill: $('uploadProgressFill'),
    uploadDetail: $('uploadDetail'),
    uploadSpeed: $('uploadSpeed'),
    selectionBar: $('selectionBar'),
    selectionCount: $('selectionCount'),
    selectAllBtn: $('selectAllBtn'),
    batchDownloadBtn: $('batchDownloadBtn'),
    batchDeleteBtn: $('batchDeleteBtn'),
    cancelSelectBtn: $('cancelSelectBtn'),
    viewer: $('viewer'),
    viewerStage: $('viewerStage'),
    viewerName: $('viewerName'),
    viewerMeta: $('viewerMeta'),
    viewerCounter: $('viewerCounter'),
    viewerCloseBtn: $('viewerCloseBtn'),
    viewerInfoBtn: $('viewerInfoBtn'),
    prevBtn: $('prevBtn'),
    nextBtn: $('nextBtn'),
    rotateBtn: $('rotateBtn'),
    zoomBtn: $('zoomBtn'),
    shareBtn: $('shareBtn'),
    downloadLink: $('downloadLink'),
    viewerDeleteBtn: $('viewerDeleteBtn'),
    infoSheet: $('infoSheet'),
    infoBody: $('infoBody'),
    infoDeleteBtn: $('infoDeleteBtn'),
    infoCloseBtn: $('infoCloseBtn'),
    confirmModal: $('confirmModal'),
    confirmTitle: $('confirmTitle'),
    confirmMessage: $('confirmMessage'),
    confirmCancelBtn: $('confirmCancelBtn'),
    confirmOkBtn: $('confirmOkBtn'),
    dropOverlay: $('dropOverlay'),
    toast: $('toast')
  };

  let toastTimer = null;

  function showToast(msg) {
    els.toast.textContent = msg;
    els.toast.classList.remove('hidden');
    clearTimeout(toastTimer);
    toastTimer = setTimeout(() => els.toast.classList.add('hidden'), 2800);
  }

  function formatBytes(bytes) {
    if (!bytes || bytes <= 0) return '0 B';
    const units = ['B', 'KB', 'MB', 'GB', 'TB'];
    const i = Math.min(Math.floor(Math.log(bytes) / Math.log(1024)), units.length - 1);
    return `${(bytes / Math.pow(1024, i)).toFixed(i === 0 ? 0 : 1)} ${units[i]}`;
  }

  function formatHeaderDate(ts) {
    const now = new Date();
    const d = new Date(ts);
    const startNow = new Date(now.getFullYear(), now.getMonth(), now.getDate());
    const startItem = new Date(d.getFullYear(), d.getMonth(), d.getDate());
    const diffDays = Math.round((startNow - startItem) / 86400000);
    if (diffDays === 0) return 'Today';
    if (diffDays === 1) return 'Yesterday';
    if (now.getFullYear() === d.getFullYear()) {
      return d.toLocaleDateString(undefined, { weekday: 'long', month: 'long', day: 'numeric' });
    }
    return d.toLocaleDateString(undefined, { month: 'long', day: 'numeric', year: 'numeric' });
  }

  function formatFullDate(ts) {
    return new Date(ts).toLocaleString(undefined, {
      month: 'short', day: 'numeric', year: 'numeric', hour: '2-digit', minute: '2-digit'
    });
  }

  function escapeHtml(str) {
    return String(str)
      .replace(/&/g, '&amp;')
      .replace(/</g, '&lt;')
      .replace(/>/g, '&gt;')
      .replace(/"/g, '&quot;')
      .replace(/'/g, '&#39;');
  }

  function maybeShowIosTip() {
    const isIos = /iPad|iPhone|iPod/.test(navigator.userAgent) ||
      (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1);
    const isStandalone = window.navigator.standalone === true ||
      window.matchMedia('(display-mode: standalone)').matches;
    if (isIos && !isStandalone && !localStorage.getItem('photohub_hide_ios_tip')) {
      els.iosTip.classList.remove('hidden');
    }
  }

  function itemKey(item) {
    return `${item.folder || ''}::${item.name}`;
  }

  function renderFolders() {
    let html = `<button class="chip ${state.selectedFolder === '' ? 'active' : ''}" data-folder="">All Folders</button>`;
    for (const f of state.folders) {
      const active = state.selectedFolder === f.name;
      html += `<button class="chip ${active ? 'active' : ''}" data-folder="${escapeHtml(f.name)}">${escapeHtml(f.name)} (${f.itemCount})</button>`;
    }
    els.folderChips.innerHTML = html;
    els.folderChips.querySelectorAll('.chip').forEach((btn) => {
      btn.onclick = () => {
        state.selectedFolder = btn.dataset.folder || '';
        state.selected.clear();
        loadMedia();
      };
    });
    const inFolder = state.selectedFolder !== '';
    els.renameFolderBtn.classList.toggle('hidden', !inFolder);
    els.deleteFolderBtn.classList.toggle('hidden', !inFolder);
  }

  async function loadMedia() {
    try {
      const folderQuery = state.selectedFolder ? `?folder=${encodeURIComponent(state.selectedFolder)}` : '';
      const [foldersRes, res] = await Promise.all([
        fetch('/api/v1/folders', { cache: 'no-store' }),
        fetch(`/api/v1/media/list${folderQuery}`, { cache: 'no-store' })
      ]);
      if (foldersRes.ok) {
        const fData = await foldersRes.json();
        state.folders = Array.isArray(fData.folders) ? fData.folders : [];
        state.clientIp = fData.clientIp || '';
        state.isolatedByIp = Boolean(fData.isolatedByIp);
      }
      if (!res.ok) throw new Error(`HTTP ${res.status}`);
      const data = await res.json();
      state.allItems = Array.isArray(data.items) ? data.items : [];
      state.serverName = data.serverName || 'Main Hub';
      state.freeSpaceBytes = data.freeSpaceBytes || 0;
      state.clientIp = data.clientIp || state.clientIp;
      state.isolatedByIp = Boolean(data.isolatedByIp ?? state.isolatedByIp);
      els.statusDot.classList.remove('offline');
      els.statusText.textContent = state.isolatedByIp && state.clientIp
        ? `Private • ${state.clientIp}`
        : `Live • ${state.serverName}`;
      renderFolders();
      render();
    } catch (err) {
      els.statusDot.classList.add('offline');
      els.statusText.textContent = 'Disconnected';
      if (state.allItems.length === 0) {
        els.gallery.innerHTML = `
          <div class="empty">
            <h3>Cannot reach Main Hub</h3>
            <p>Make sure this device is on the same Wi-Fi network and Main Hub is running.</p>
            <button class="primary-pill" id="retryBtn">Retry</button>
          </div>`;
        const retryBtn = $('retryBtn');
        if (retryBtn) retryBtn.onclick = loadMedia;
      }
      showToast(`Refresh failed: ${err.message}`);
    }
  }

  function computeFiltered() {
    let list = state.allItems.slice();
    if (state.filter === 'photos') list = list.filter((i) => !i.isVideo);
    if (state.filter === 'videos') list = list.filter((i) => i.isVideo);
    if (state.search.trim()) {
      const q = state.search.trim().toLowerCase();
      list = list.filter((i) => i.name.toLowerCase().includes(q));
    }
    if (state.sort === 'newest') list.sort((a, b) => b.dateModified - a.dateModified);
    if (state.sort === 'oldest') list.sort((a, b) => a.dateModified - b.dateModified);
    if (state.sort === 'largest') list.sort((a, b) => b.sizeBytes - a.sizeBytes);
    state.filtered = list;
  }

  function render() {
    computeFiltered();
    const countLabel = state.allItems.length === 1 ? '1 item' : `${state.allItems.length} items`;
    els.vaultMeta.textContent = `${countLabel} • ${formatBytes(state.freeSpaceBytes)} free`;

    if (state.filtered.length === 0) {
      const filteredOut = state.allItems.length > 0;
      els.gallery.innerHTML = `
        <div class="empty">
          <h3>${filteredOut ? 'No matching media' : 'No media yet'}</h3>
          <p>${filteredOut ? 'Try changing the filter or search term.' : 'Tap Upload to send photos and videos from this device straight to your Main Hub.'}</p>
        </div>`;
      updateSelectionBar();
      return;
    }

    const useDateGroups = state.sort !== 'largest';
    const groups = new Map();
    if (useDateGroups) {
      for (const item of state.filtered) {
        const key = formatHeaderDate(item.dateModified);
        if (!groups.has(key)) groups.set(key, []);
        groups.get(key).push(item);
      }
    } else {
      groups.set('Largest first', state.filtered);
    }

    let html = '';
    let globalIdx = 0;
    for (const [label, items] of groups.entries()) {
      html += `<section class="date-group">`;
      html += `<div class="date-header"><h2>${escapeHtml(label)}</h2><span>${items.length}</span></div>`;
      html += `<div class="grid">`;
      for (const item of items) {
        const key = itemKey(item);
        const selected = state.selected.has(key);
        html += `
          <div class="tile ${selected ? 'selected' : ''}" data-idx="${globalIdx}" data-key="${escapeHtml(key)}">
            <img loading="lazy" src="${item.thumbUrl}" alt="${escapeHtml(item.name)}" />
            ${item.folder && !state.selectedFolder && !state.selectMode ? `<div class="folder-tag">${escapeHtml(item.folder)}</div>` : ''}
            ${state.selectMode ? `<div class="check-circle">${selected ? `<svg viewBox="0 0 24 24"><path d="M9 16.17 4.83 12l-1.42 1.41L9 19 21 7l-1.41-1.41z"/></svg>` : ''}</div>` : ''}
            ${item.isVideo ? `<div class="video-badge"><svg viewBox="0 0 24 24"><path d="M8 5v14l11-7z"/></svg>${formatBytes(item.sizeBytes)}</div>` : ''}
          </div>`;
        globalIdx++;
      }
      html += `</div></section>`;
    }

    els.gallery.innerHTML = html;
    els.gallery.querySelectorAll('.tile').forEach((tile) => {
      tile.addEventListener('click', () => {
        const idx = Number(tile.dataset.idx);
        const key = tile.dataset.key;
        if (state.selectMode) {
          toggleSelect(key);
        } else {
          openViewer(idx);
        }
      });
    });

    updateSelectionBar();
  }

  function toggleSelect(name) {
    if (state.selected.has(name)) state.selected.delete(name);
    else state.selected.add(name);
    render();
  }

  function setSelectMode(on) {
    state.selectMode = on;
    if (!on) state.selected.clear();
    els.selectModeBtn.classList.toggle('active', on);
    els.selectModeBtn.textContent = on ? 'Selecting' : 'Select';
    render();
  }

  function updateSelectionBar() {
    const show = state.selectMode && state.selected.size > 0;
    els.selectionBar.classList.toggle('hidden', !show);
    if (show) {
      els.selectionCount.textContent = `${state.selected.size} selected`;
    }
  }

  // Upload Flow (Handshake dedup + XHR streaming progress)
  function sanitizeHeaderFileName(name) {
    const cleaned = (name || 'media.bin').replace(/[^\x20-\x7E]/g, '_').replace(/[/\\]/g, '_').trim();
    return cleaned || 'media.bin';
  }

  async function computeSha256IfAvailable(file) {
    if (!window.crypto || !window.crypto.subtle) return null;
    try {
      const buf = await file.arrayBuffer();
      const digest = await window.crypto.subtle.digest('SHA-256', buf);
      return Array.from(new Uint8Array(digest)).map((b) => b.toString(16).padStart(2, '0')).join('');
    } catch {
      return null;
    }
  }

  function uploadFileXhr(file, safeName, mediaId, sha256, onProgress) {
    return new Promise((resolve, reject) => {
      const xhr = new XMLHttpRequest();
      const startTime = Date.now();
      let lastTime = startTime;
      let lastLoaded = 0;

      xhr.open('POST', '/api/v1/media/upload', true);
      xhr.setRequestHeader('X-Media-Id', mediaId);
      xhr.setRequestHeader('X-File-Name', safeName);
      if (state.selectedFolder) xhr.setRequestHeader('X-Folder-Name', sanitizeHeaderFileName(state.selectedFolder));
      if (sha256) xhr.setRequestHeader('X-Expected-Sha256', sha256);

      xhr.upload.onprogress = (e) => {
        if (!e.lengthComputable) return;
        const now = Date.now();
        const dt = Math.max(now - lastTime, 1);
        const speed = ((e.loaded - lastLoaded) * 1000) / dt;
        if (now - lastTime >= 150 || e.loaded === e.total) {
          onProgress(e.loaded, e.total, speed);
          lastTime = now;
          lastLoaded = e.loaded;
        }
      };

      xhr.onload = () => {
        if (xhr.status >= 200 && xhr.status < 300) {
          try {
            resolve(JSON.parse(xhr.responseText));
          } catch {
            resolve({ status: 'VERIFIED' });
          }
        } else {
          reject(new Error(`HTTP ${xhr.status}: ${xhr.responseText || 'Upload failed'}`));
        }
      };
      xhr.onerror = () => reject(new Error('Network error'));
      xhr.send(file);
    });
  }

  async function handleFilesUpload(fileList) {
    const files = Array.from(fileList || []);
    if (files.length === 0 || state.uploading) return;

    state.uploading = true;
    els.uploadPanel.classList.remove('hidden');
    els.uploadTitle.textContent = 'Checking duplicates…';
    els.uploadCounter.textContent = `0 / ${files.length}`;
    els.uploadProgressFill.style.width = '0%';
    els.uploadDetail.textContent = '';
    els.uploadSpeed.textContent = '';

    const manifests = files.map((file, idx) => {
      const safeName = sanitizeHeaderFileName(file.name);
      return {
        id: `${Date.now()}_${idx}`,
        fileName: safeName,
        mimeType: file.type || 'application/octet-stream',
        sizeBytes: file.size || 0,
        dateModified: file.lastModified || Date.now(),
        file
      };
    });

    try {
      const handshakeRes = await fetch('/api/v1/batch/handshake', {
        method: 'POST',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({
          deviceName: 'iOS / Web Browser',
          deviceId: 'web-client',
          folder: state.selectedFolder,
          items: manifests.map(({ file, ...m }) => m)
        })
      });
      if (!handshakeRes.ok) throw new Error(`Handshake HTTP ${handshakeRes.status}`);
      const handshake = await handshakeRes.json();

      const acceptedSet = new Set(handshake.acceptedItemIds || []);
      const toUpload = manifests.filter((m) => acceptedSet.has(m.id));
      const skipped = (handshake.duplicateItemIds || []).length;

      let uploaded = 0;
      let failed = 0;

      for (let i = 0; i < toUpload.length; i++) {
        const entry = toUpload[i];
        els.uploadTitle.textContent = `Uploading ${entry.fileName}`;
        els.uploadCounter.textContent = `${i + 1} / ${toUpload.length}`;
        els.uploadDetail.textContent = skipped > 0 ? `${skipped} duplicate(s) skipped` : '';

        try {
          const sha256 = await computeSha256IfAvailable(entry.file);
          await uploadFileXhr(entry.file, entry.fileName, entry.id, sha256, (loaded, total, speed) => {
            const pct = total > 0 ? Math.min(100, Math.round((loaded / total) * 100)) : 0;
            els.uploadProgressFill.style.width = `${pct}%`;
            els.uploadSpeed.textContent = `${(speed / (1024 * 1024)).toFixed(1)} MB/s`;
          });
          uploaded++;
        } catch (err) {
          failed++;
          els.uploadDetail.textContent = `Failed: ${err.message}`;
        }
      }

      els.uploadProgressFill.style.width = failed === 0 ? '100%' : els.uploadProgressFill.style.width;
      els.uploadTitle.textContent = toUpload.length === 0
        ? `All ${skipped} items already on Hub`
        : `Uploaded ${uploaded}` + (skipped ? ` • ${skipped} skipped` : '') + (failed ? ` • ${failed} failed` : '');
      els.uploadSpeed.textContent = '';

      showToast(els.uploadTitle.textContent);
      await loadMedia();
      setTimeout(() => {
        if (!state.uploading) els.uploadPanel.classList.add('hidden');
      }, 3200);
    } catch (err) {
      els.uploadTitle.textContent = 'Upload failed';
      els.uploadDetail.textContent = err.message;
      showToast(`Upload failed: ${err.message}`);
    } finally {
      state.uploading = false;
      els.fileInput.value = '';
    }
  }

  // Viewer
  function openViewer(index) {
    if (index < 0 || index >= state.filtered.length) return;
    state.viewerIndex = index;
    state.rotation = 0;
    state.zoomed = false;
    els.viewer.classList.remove('hidden', 'chrome-hidden');
    document.body.style.overflow = 'hidden';
    renderViewerItem();
  }

  function closeViewer() {
    els.viewer.classList.add('hidden');
    els.viewerStage.innerHTML = '';
    document.body.style.overflow = '';
    state.viewerIndex = -1;
  }

  function applyMediaTransform() {
    const mediaEl = els.viewerStage.querySelector('img, video');
    if (!mediaEl) return;
    const scale = (!mediaEl.matches('video') && state.zoomed) ? 2.4 : 1;
    mediaEl.style.transform = `rotate(${state.rotation}deg) scale(${scale})`;
  }

  function renderViewerItem() {
    const item = state.filtered[state.viewerIndex];
    if (!item) return closeViewer();

    els.viewerName.textContent = item.name;
    els.viewerMeta.textContent = `${formatFullDate(item.dateModified)} • ${formatBytes(item.sizeBytes)}`;
    els.viewerCounter.textContent = `${state.viewerIndex + 1} / ${state.filtered.length}`;
    els.prevBtn.disabled = state.viewerIndex <= 0;
    els.nextBtn.disabled = state.viewerIndex >= state.filtered.length - 1;
    els.downloadLink.href = item.downloadUrl;
    els.downloadLink.setAttribute('download', item.name);
    els.zoomBtn.classList.toggle('hidden', item.isVideo);
    els.shareBtn.classList.toggle('hidden', !navigator.share);

    els.viewerStage.innerHTML = '';
    if (item.isVideo) {
      const video = document.createElement('video');
      video.src = item.streamUrl;
      video.controls = true;
      video.playsInline = true;
      video.autoplay = true;
      video.preload = 'metadata';
      els.viewerStage.appendChild(video);
    } else {
      const img = document.createElement('img');
      img.src = item.streamUrl;
      img.alt = item.name;
      img.addEventListener('click', () => {
        els.viewer.classList.toggle('chrome-hidden');
      });
      img.addEventListener('dblclick', (e) => {
        e.stopPropagation();
        state.zoomed = !state.zoomed;
        applyMediaTransform();
      });
      els.viewerStage.appendChild(img);
    }
    applyMediaTransform();
  }

  function navigateViewer(delta) {
    const next = state.viewerIndex + delta;
    if (next < 0 || next >= state.filtered.length) return;
    state.viewerIndex = next;
    state.rotation = 0;
    state.zoomed = false;
    renderViewerItem();
  }

  async function shareCurrentItem() {
    const item = state.filtered[state.viewerIndex];
    if (!item || !navigator.share) return;
    try {
      showToast('Preparing file…');
      const res = await fetch(item.streamUrl);
      const blob = await res.blob();
      const file = new File([blob], item.name, { type: item.mimeType || blob.type });
      if (navigator.canShare && navigator.canShare({ files: [file] })) {
        await navigator.share({ files: [file], title: item.name });
      } else {
        await navigator.share({ title: item.name, url: window.location.origin + item.streamUrl });
      }
    } catch (err) {
      if (err.name !== 'AbortError') showToast('Share unavailable — use Download');
    }
  }

  // Delete Flow
  function askConfirmDelete(keys) {
    if (!keys.length) return;
    state.pendingConfirm = { type: 'media', keys };
    els.confirmTitle.textContent = keys.length === 1 ? 'Delete from Main Hub?' : `Delete ${keys.length} items?`;
    els.confirmMessage.textContent = keys.length === 1
      ? `"${keys[0].split('::')[1]}" will be permanently removed from the Main Hub vault.`
      : `${keys.length} selected items will be permanently removed from the Main Hub vault.`;
    els.confirmModal.classList.remove('hidden');
  }

  function askConfirmDeleteFolder(folderName) {
    state.pendingConfirm = { type: 'folder', folderName };
    els.confirmTitle.textContent = `Delete "${folderName}"?`;
    els.confirmMessage.textContent = `This removes the folder "${folderName}" and all files inside it from the Main Hub.`;
    els.confirmModal.classList.remove('hidden');
  }

  async function deleteItemsFromHub(keys) {
    let deleted = 0;
    let failed = 0;
    for (const key of keys) {
      const [folder, ...rest] = key.split('::');
      const name = rest.join('::');
      const fq = folder ? `?folder=${encodeURIComponent(folder)}` : '';
      try {
        const res = await fetch(`/api/v1/media/${encodeURIComponent(name)}${fq}`, { method: 'DELETE' });
        if (res.ok) {
          deleted++;
          state.selected.delete(key);
        } else {
          failed++;
        }
      } catch {
        failed++;
      }
    }
    showToast(failed === 0 ? `Deleted ${deleted} from Hub` : `Deleted ${deleted}, ${failed} failed`);
    els.infoSheet.classList.add('hidden');
    if (state.viewerIndex >= 0) closeViewer();
    await loadMedia();
    if (state.selected.size === 0 && state.selectMode) setSelectMode(false);
  }

  async function downloadBatch(keys) {
    showToast(`Starting ${keys.length} download(s)…`);
    for (const key of keys) {
      const item = state.allItems.find((i) => itemKey(i) === key);
      if (!item) continue;
      const a = document.createElement('a');
      a.href = item.downloadUrl;
      a.download = item.name;
      document.body.appendChild(a);
      a.click();
      a.remove();
      await new Promise((r) => setTimeout(r, 350));
    }
  }

  function openInfoSheet() {
    const item = state.filtered[state.viewerIndex];
    if (!item) return;
    els.infoBody.innerHTML = `
      <div class="info-row"><span>File Name</span><strong>${escapeHtml(item.name)}</strong></div>
      <div class="info-row"><span>Type</span><strong>${item.isVideo ? 'Video' : 'Photo'} (${escapeHtml(item.mimeType)})</strong></div>
      <div class="info-row"><span>Size</span><strong>${formatBytes(item.sizeBytes)}</strong></div>
      <div class="info-row"><span>Modified</span><strong>${formatFullDate(item.dateModified)}</strong></div>
    `;
    els.infoSheet.classList.remove('hidden');
  }

  // Event wiring
  els.uploadBtn.onclick = () => els.fileInput.click();
  els.fileInput.onchange = (e) => handleFilesUpload(e.target.files);
  els.refreshBtn.onclick = loadMedia;

  els.searchToggleBtn.onclick = () => {
    const hidden = els.searchBar.classList.toggle('hidden');
    if (!hidden) els.searchInput.focus();
  };
  els.searchInput.oninput = (e) => { state.search = e.target.value; render(); };
  els.clearSearchBtn.onclick = () => { state.search = ''; els.searchInput.value = ''; els.searchBar.classList.add('hidden'); render(); };

  document.querySelectorAll('.chip[data-filter]').forEach((btn) => {
    btn.onclick = () => {
      document.querySelectorAll('.chip[data-filter]').forEach((b) => b.classList.remove('active'));
      btn.classList.add('active');
      state.filter = btn.dataset.filter;
      render();
    };
  });

  els.sortBtn.onclick = () => {
    const nextIdx = (SORT_ORDER.indexOf(state.sort) + 1) % SORT_ORDER.length;
    state.sort = SORT_ORDER[nextIdx];
    els.sortBtn.textContent = SORT_LABELS[state.sort];
    render();
  };

  els.gridBtn.onclick = () => {
    state.gridIndex = (state.gridIndex + 1) % GRID_SIZES.length;
    document.documentElement.style.setProperty('--grid-min', GRID_SIZES[state.gridIndex]);
  };

  els.newFolderBtn.onclick = () => {
    state.folderModalMode = 'create';
    els.folderModalTitle.textContent = 'New Folder';
    els.folderNameInput.value = '';
    els.folderModal.classList.remove('hidden');
    setTimeout(() => els.folderNameInput.focus(), 50);
  };
  els.renameFolderBtn.onclick = () => {
    if (!state.selectedFolder) return;
    state.folderModalMode = 'rename';
    els.folderModalTitle.textContent = 'Rename Folder';
    els.folderNameInput.value = state.selectedFolder;
    els.folderModal.classList.remove('hidden');
    setTimeout(() => els.folderNameInput.focus(), 50);
  };
  els.deleteFolderBtn.onclick = () => {
    if (state.selectedFolder) askConfirmDeleteFolder(state.selectedFolder);
  };
  els.folderCancelBtn.onclick = () => els.folderModal.classList.add('hidden');
  els.folderModal.onclick = (e) => { if (e.target === els.folderModal) els.folderModal.classList.add('hidden'); };
  els.folderSaveBtn.onclick = async () => {
    const name = els.folderNameInput.value.trim();
    if (!name) return;
    els.folderModal.classList.add('hidden');
    try {
      if (state.folderModalMode === 'create') {
        const res = await fetch('/api/v1/folders', {
          method: 'POST',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({ name })
        });
        if (!res.ok) throw new Error(await res.text());
        const info = await res.json();
        state.selectedFolder = info.name;
        showToast(`Created folder "${info.name}"`);
      } else {
        const res = await fetch(`/api/v1/folders/${encodeURIComponent(state.selectedFolder)}`, {
          method: 'PUT',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({ newName: name })
        });
        if (!res.ok) throw new Error(await res.text());
        const info = await res.json();
        state.selectedFolder = info.name;
        showToast(`Renamed to "${info.name}"`);
      }
      await loadMedia();
    } catch (err) {
      showToast(`Folder error: ${err.message}`);
    }
  };

  els.selectModeBtn.onclick = () => setSelectMode(!state.selectMode);
  els.cancelSelectBtn.onclick = () => setSelectMode(false);
  els.selectAllBtn.onclick = () => {
    if (state.selected.size === state.filtered.length) state.selected.clear();
    else state.filtered.forEach((i) => state.selected.add(itemKey(i)));
    render();
  };
  els.batchDownloadBtn.onclick = () => downloadBatch(Array.from(state.selected));
  els.batchDeleteBtn.onclick = () => askConfirmDelete(Array.from(state.selected));

  els.viewerCloseBtn.onclick = closeViewer;
  els.prevBtn.onclick = () => navigateViewer(-1);
  els.nextBtn.onclick = () => navigateViewer(1);
  els.rotateBtn.onclick = () => { state.rotation += 90; applyMediaTransform(); };
  els.zoomBtn.onclick = () => { state.zoomed = !state.zoomed; applyMediaTransform(); };
  els.shareBtn.onclick = shareCurrentItem;
  els.viewerInfoBtn.onclick = openInfoSheet;
  els.viewerDeleteBtn.onclick = () => {
    const item = state.filtered[state.viewerIndex];
    if (item) askConfirmDelete([itemKey(item)]);
  };

  els.infoCloseBtn.onclick = () => els.infoSheet.classList.add('hidden');
  els.infoSheet.onclick = (e) => { if (e.target === els.infoSheet) els.infoSheet.classList.add('hidden'); };
  els.infoDeleteBtn.onclick = () => {
    const item = state.filtered[state.viewerIndex];
    if (item) askConfirmDelete([itemKey(item)]);
  };

  els.confirmCancelBtn.onclick = () => { state.pendingConfirm = null; els.confirmModal.classList.add('hidden'); };
  els.confirmModal.onclick = (e) => { if (e.target === els.confirmModal) { state.pendingConfirm = null; els.confirmModal.classList.add('hidden'); } };
  els.confirmOkBtn.onclick = async () => {
    const pending = state.pendingConfirm;
    state.pendingConfirm = null;
    els.confirmModal.classList.add('hidden');
    if (!pending) return;
    if (pending.type === 'folder') {
      try {
        const res = await fetch(`/api/v1/folders/${encodeURIComponent(pending.folderName)}?recursive=1`, { method: 'DELETE' });
        if (!res.ok) throw new Error(await res.text());
        if (state.selectedFolder === pending.folderName) state.selectedFolder = '';
        showToast(`Deleted folder "${pending.folderName}"`);
        await loadMedia();
      } catch (err) {
        showToast(`Delete failed: ${err.message}`);
      }
    } else {
      deleteItemsFromHub(pending.keys);
    }
  };

  els.dismissIosTip.onclick = () => {
    localStorage.setItem('photohub_hide_ios_tip', '1');
    els.iosTip.classList.add('hidden');
  };

  // Touch swipe in viewer
  let touchStartX = 0;
  let touchStartY = 0;
  els.viewerStage.addEventListener('touchstart', (e) => {
    if (e.touches.length !== 1 || state.zoomed) return;
    touchStartX = e.touches[0].clientX;
    touchStartY = e.touches[0].clientY;
  }, { passive: true });
  els.viewerStage.addEventListener('touchend', (e) => {
    if (state.zoomed || e.changedTouches.length !== 1) return;
    const dx = e.changedTouches[0].clientX - touchStartX;
    const dy = e.changedTouches[0].clientY - touchStartY;
    if (Math.abs(dx) > 55 && Math.abs(dx) > Math.abs(dy) * 1.4) {
      navigateViewer(dx < 0 ? 1 : -1);
    }
  }, { passive: true });

  // Keyboard shortcuts (iPad / desktop)
  document.addEventListener('keydown', (e) => {
    if (state.viewerIndex < 0) return;
    if (e.key === 'ArrowLeft') navigateViewer(-1);
    if (e.key === 'ArrowRight') navigateViewer(1);
    if (e.key === 'Escape') closeViewer();
    if (e.key.toLowerCase() === 'r') { state.rotation += 90; applyMediaTransform(); }
  });

  // Drag-and-drop upload (iPad / desktop)
  let dragDepth = 0;
  window.addEventListener('dragenter', (e) => {
    e.preventDefault();
    dragDepth++;
    els.dropOverlay.classList.remove('hidden');
  });
  window.addEventListener('dragover', (e) => e.preventDefault());
  window.addEventListener('dragleave', () => {
    dragDepth = Math.max(0, dragDepth - 1);
    if (dragDepth === 0) els.dropOverlay.classList.add('hidden');
  });
  window.addEventListener('drop', (e) => {
    e.preventDefault();
    dragDepth = 0;
    els.dropOverlay.classList.add('hidden');
    if (e.dataTransfer && e.dataTransfer.files.length) handleFilesUpload(e.dataTransfer.files);
  });

  maybeShowIosTip();
  loadMedia();
})();
