import { initializeApp, getApps, getApp } from "https://www.gstatic.com/firebasejs/11.4.0/firebase-app.js";
import { getAuth, signInWithEmailAndPassword, signOut, createUserWithEmailAndPassword, updateProfile } from "https://www.gstatic.com/firebasejs/11.4.0/firebase-auth.js";
import {
  getFirestore, collection, doc, setDoc, updateDoc, deleteDoc,
  getDocs, writeBatch, serverTimestamp, Timestamp, arrayUnion, arrayRemove
} from "https://www.gstatic.com/firebasejs/11.4.0/firebase-firestore.js";

let auth = null;
let db = null;

const state = {
  firebaseConfig: null,
  songs: [],
  artists: [],
  genres: [],
  albums: [],
  playlists: [],
  users: [],
  selectedSongIds: new Set(),
  songArtistIds: [],
  songGenreIds: [],
  songPlaylistIds: [],
  batchEditArtistIds: [],
  batchEditGenreIds: [],
  userFormArtistId: "",
  editing: { songId: null, artistId: null, genreId: null, albumId: null, playlistId: null, userId: null },
  pickerContext: null, // { mode, multi, items, selectedIds: Set, extra }
  assignContext: null // { type: 'artist'|'genre'|'album'|'playlist', targetId, targetLabel, checkedIds: Set }
};

const savedCfg = localStorage.getItem("melodia_fb_cfg");
if (savedCfg) document.getElementById("cfgInput").value = savedCfg;

const slug = (text, prefix) => prefix + "_" + (text || "item").trim().toLowerCase().replace(/[^a-z0-9]+/g, "_").replace(/^_|_$/g, "").slice(0, 40);
const makeId = (prefix) => prefix + "_" + Date.now().toString(36) + Math.random().toString(36).slice(2, 5);

function getCurrentUtcYearMonth() {
  const now = new Date();
  return `${now.getUTCFullYear()}-${String(now.getUTCMonth() + 1).padStart(2, "0")}`;
}

function parseMonthlyListenersCount(raw) {
  const cleaned = String(raw ?? "").trim().replace(/,/g, "").toUpperCase();
  if (!cleaned) return 0;
  let mult = 1;
  let numStr = cleaned;
  if (cleaned.endsWith("B")) { mult = 1e9; numStr = cleaned.slice(0, -1); }
  else if (cleaned.endsWith("M")) { mult = 1e6; numStr = cleaned.slice(0, -1); }
  else if (cleaned.endsWith("K")) { mult = 1e3; numStr = cleaned.slice(0, -1); }
  const val = parseFloat(numStr);
  return Number.isFinite(val) && val > 0 ? Math.round(val * mult) : 0;
}

function formatFirebaseError(err) {
  if (!err) return "Unknown error";
  const code = err.code ? `[${err.code}] ` : "";
  const msg = err.message || String(err);
  if (err.code === "permission-denied") {
    return `${code}${msg} — Kiểm tra tài khoản đã Sign In với role "admin" và đã deploy firestore.rules chưa.`;
  }
  if (err.code === "unauthenticated") {
    return `${code}${msg} — Vui lòng đăng nhập Admin trước khi thao tác.`;
  }
  return `${code}${msg}`;
}

function showToast(msg, variant = "success") {
  const container = document.getElementById("toastContainer");
  if (!container) return;
  const toast = document.createElement("div");
  toast.className = `toast${variant === "error" ? " error" : variant === "warn" ? " warn" : ""}`;
  toast.textContent = msg;
  container.appendChild(toast);
  setTimeout(() => {
    toast.remove();
  }, variant === "error" ? 6500 : 3500);
}

function appendErrorLog(source, msg) {
  const panel = document.getElementById("adminErrorPanel");
  const list = document.getElementById("errorLogList");
  const countEl = document.getElementById("errorLogCount");
  if (!panel || !list || !countEl) return;
  panel.style.display = "block";
  const item = document.createElement("div");
  item.className = "error-log-item";
  const timeStr = new Date().toLocaleTimeString();
  item.textContent = `[${timeStr}] ${source}: ${msg}`;
  list.prepend(item);
  countEl.textContent = String(list.children.length);
}

window.clearErrorLog = () => {
  const panel = document.getElementById("adminErrorPanel");
  const list = document.getElementById("errorLogList");
  const countEl = document.getElementById("errorLogCount");
  if (list) list.innerHTML = "";
  if (countEl) countEl.textContent = "0";
  if (panel) panel.style.display = "none";
};

function reportStatusError(statusId, prefix, err) {
  const formatted = formatFirebaseError(err);
  const full = prefix ? `${prefix}: ${formatted}` : formatted;
  setStatus(statusId, full, true);
  return full;
}

window.addEventListener("error", (event) => {
  const msg = event?.error ? formatFirebaseError(event.error) : (event?.message || "Unexpected script error");
  appendErrorLog("UnhandledError", msg);
  showToast("Lỗi hệ thống: " + msg, "error");
});

window.addEventListener("unhandledrejection", (event) => {
  const msg = formatFirebaseError(event?.reason);
  appendErrorLog("UnhandledPromise", msg);
  showToast("Lỗi bất đồng bộ: " + msg, "error");
});

function setStatus(id, msg, isError = false) {
  const el = document.getElementById(id);
  if (el) {
    el.textContent = msg;
    el.classList.toggle("error", isError);
  }
  if (!msg) return;
  if (isError) {
    appendErrorLog(id || "Admin", msg);
    showToast(msg, "error");
  } else {
    showToast(msg, "success");
  }
}

function requireDb({ requireSignedIn = true } = {}) {
  if (!db) {
    const msg = "Chưa kết nối Firebase. Vui lòng dán Web Config và bấm Initialize Firebase trước.";
    appendErrorLog("requireDb", msg);
    showToast(msg, "error");
    return false;
  }
  if (requireSignedIn && !auth?.currentUser) {
    const msg = "Chưa đăng nhập Admin (Sign In). Thao tác có thể bị Firestore từ chối.";
    appendErrorLog("AuthCheck", msg);
    showToast(msg, "warn");
  }
  return true;
}

function formatDateInput(ts) {
  if (!ts || typeof ts.toDate !== "function") return "";
  const d = ts.toDate();
  const pad = (n) => String(n).padStart(2, "0");
  return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
}

function formatDisplayDate(ts) {
  if (!ts || typeof ts.toDate !== "function") return "—";
  const d = ts.toDate();
  const pad = (n) => String(n).padStart(2, "0");
  return `${pad(d.getDate())}/${pad(d.getMonth() + 1)}/${d.getFullYear()}`;
}

function parseDateInputEl(inputId, fieldLabel = "Release Date") {
  const el = document.getElementById(inputId);
  if (!el) return null;
  if (el.validity && !el.validity.valid) {
    throw new Error(`${fieldLabel} không hợp lệ hoặc chưa chọn đủ Ngày/Tháng/Năm.`);
  }
  const raw = el.value.trim();
  if (!raw) return null;
  return parseDateString(raw, fieldLabel);
}

function parseDateString(raw, fieldLabel = "Release Date") {
  const str = String(raw || "").trim();
  if (!str) return null;
  const dateOnlyMatch = /^(\d{4})-(\d{2})-(\d{2})$/.exec(str);
  if (dateOnlyMatch) {
    const y = Number(dateOnlyMatch[1]);
    const m = Number(dateOnlyMatch[2]);
    const day = Number(dateOnlyMatch[3]);
    const d = new Date(y, m - 1, day, 0, 0, 0, 0);
    if (d.getFullYear() !== y || d.getMonth() !== m - 1 || d.getDate() !== day) {
      throw new Error(`${fieldLabel} không hợp lệ: ${str}`);
    }
    return d;
  }
  const d = new Date(str);
  if (Number.isNaN(d.getTime())) {
    throw new Error(`${fieldLabel} không hợp lệ: ${str}`);
  }
  return d;
}

function makeCell(text) {
  const td = document.createElement("td");
  td.textContent = text;
  return td;
}

function makeBtn(label, cls, onClick) {
  const btn = document.createElement("button");
  btn.type = "button";
  btn.className = cls;
  btn.textContent = label;
  btn.onclick = onClick;
  return btn;
}

async function commitBatches(ops) {
  for (let i = 0; i < ops.length; i += 450) {
    const batch = writeBatch(db);
    ops.slice(i, i + 450).forEach((fn) => fn(batch));
    await batch.commit();
  }
}

// ==================== CONNECTION & AUTH ====================
window.initFirebase = () => {
  try {
    const raw = document.getElementById("cfgInput").value.trim();
    const cfg = JSON.parse(raw);
    localStorage.setItem("melodia_fb_cfg", raw);
    state.firebaseConfig = cfg;
    const app = getApps().some((a) => a.name === "[DEFAULT]") ? getApp("[DEFAULT]") : initializeApp(cfg);
    auth = getAuth(app);
    db = getFirestore(app);
    setStatus("connStatus", "Connected to project: " + cfg.projectId);
  } catch (e) {
    setStatus("connStatus", "Invalid JSON config: " + e.message, true);
  }
};

async function createAuthAccountWithoutSigningOutAdmin(email, password, displayName) {
  if (!state.firebaseConfig) throw new Error("Firebase config not initialized.");
  const secondaryName = "secondaryUserCreator";
  const secApp = getApps().some((a) => a.name === secondaryName)
    ? getApp(secondaryName)
    : initializeApp(state.firebaseConfig, secondaryName);
  const secAuth = getAuth(secApp);
  const cred = await createUserWithEmailAndPassword(secAuth, email, password);
  if (displayName) {
    await updateProfile(cred.user, { displayName });
  }
  const uid = cred.user.uid;
  await signOut(secAuth);
  return uid;
}

window.signInAdmin = async () => {
  if (!auth) return alert("Initialize Firebase first.");
  try {
    const cred = await signInWithEmailAndPassword(
      auth,
      document.getElementById("adminEmail").value.trim(),
      document.getElementById("adminPassword").value
    );
    setStatus("authStatus", "Signed in as " + cred.user.email);
    await window.refreshAllData();
  } catch (e) {
    setStatus("authStatus", "Auth error: " + e.message, true);
  }
};

window.signOutAdmin = async () => {
  if (!auth) return;
  await signOut(auth);
  setStatus("authStatus", "Signed out.");
};

window.switchTab = (tabName) => {
  document.querySelectorAll(".tab-btn").forEach((b) => b.classList.toggle("active", b.dataset.tab === tabName));
  document.querySelectorAll(".tab-panel").forEach((p) => p.classList.toggle("active", p.id === "tab-" + tabName));
};

window.refreshAllData = async ({ rethrowOnError = false } = {}) => {
  if (!requireDb({ requireSignedIn: false })) return false;
  try {
    let usersWarning = null;
    const [songsSnap, artistsSnap, genresSnap, albumsSnap, playlistsSnap, usersSnap] = await Promise.all([
      getDocs(collection(db, "songs")),
      getDocs(collection(db, "artists")),
      getDocs(collection(db, "genres")),
      getDocs(collection(db, "albums")),
      getDocs(collection(db, "curatedPlaylists")),
      getDocs(collection(db, "users")).catch((err) => {
        usersWarning = formatFirebaseError(err);
        return { docs: [] };
      })
    ]);

    state.songs = songsSnap.docs.map((d) => ({ id: d.id, ...d.data() }));
    state.artists = artistsSnap.docs.map((d) => ({ id: d.id, ...d.data() }));
    state.genres = genresSnap.docs.map((d) => ({ id: d.id, ...d.data() }));
    state.albums = albumsSnap.docs.map((d) => ({ id: d.id, ...d.data() }));
    state.playlists = playlistsSnap.docs.map((d) => ({ id: d.id, ...d.data() }));
    state.users = usersSnap.docs.map((d) => ({ id: d.id, ...d.data() }));

    const existingIds = new Set(state.songs.map((s) => s.id));
    state.selectedSongIds = new Set([...state.selectedSongIds].filter((id) => existingIds.has(id)));

    populateReferenceDropdowns();
    renderSongsTable();
    renderArtistsTable();
    renderGenresTable();
    renderAlbumsTable();
    renderPlaylistsTable();
    renderUsersTable();
    updateBulkBar();
    if (usersWarning) {
      appendErrorLog("LoadUsers", usersWarning);
    }
    return true;
  } catch (e) {
    reportStatusError("authStatus", "Load failed", e);
    if (rethrowOnError) throw e;
    return false;
  }
};

function populateReferenceDropdowns() {
  const sel = document.getElementById("songsGenreFilter");
  const prev = sel.value;
  sel.innerHTML = "";
  const defOpt = document.createElement("option");
  defOpt.value = "";
  defOpt.textContent = "All Genres (Tất cả thể loại)";
  sel.appendChild(defOpt);
  state.genres.forEach((g) => {
    const opt = document.createElement("option");
    opt.value = g.id;
    opt.textContent = `${g.name} (${g.id})`;
    sel.appendChild(opt);
  });
  if ([...sel.options].some((o) => o.value === prev)) sel.value = prev;

  renderSongPickersUI();
  updateAlbumArtistBadge();
  populateBulkTargetOptions();
}

function renderSelectedChips(containerId, items, selectedIds, onRemove, emptyText) {
  const container = document.getElementById(containerId);
  if (!container) return;
  container.innerHTML = "";
  const byId = new Map(items.map((it) => [it.id, it.name || it.title || it.id]));
  const valid = selectedIds.filter((id) => byId.has(id));
  if (valid.length === 0) {
    const span = document.createElement("span");
    span.className = "hint";
    span.style.margin = "0";
    span.textContent = emptyText;
    container.appendChild(span);
    return;
  }
  valid.forEach((id) => {
    const chip = document.createElement("span");
    chip.className = "selected-chip";
    const label = document.createElement("span");
    label.textContent = byId.get(id);
    const rm = document.createElement("button");
    rm.type = "button";
    rm.textContent = "×";
    rm.onclick = () => onRemove(id);
    chip.appendChild(label);
    chip.appendChild(rm);
    container.appendChild(chip);
  });
}

function renderSongPickersUI() {
  renderSelectedChips(
    "songArtistsChips",
    state.artists,
    state.songArtistIds,
    (id) => {
      state.songArtistIds = state.songArtistIds.filter((x) => x !== id);
      renderSongPickersUI();
    },
    "No artists selected"
  );

  const albumId = document.getElementById("songAlbumId").value.trim();
  const albumObj = state.albums.find((a) => a.id === albumId);
  document.getElementById("songAlbumBadge").textContent = albumObj
    ? `${albumObj.title} (${albumObj.id})`
    : (albumId && albumId !== "alb_single" ? `Custom: ${albumId}` : "Single (none)");

  renderSelectedChips(
    "songGenresChips",
    state.genres,
    state.songGenreIds,
    (id) => {
      state.songGenreIds = state.songGenreIds.filter((x) => x !== id);
      renderSongPickersUI();
    },
    "No genres selected"
  );

  renderSelectedChips(
    "songPlaylistsChips",
    state.playlists,
    state.songPlaylistIds,
    (id) => {
      state.songPlaylistIds = state.songPlaylistIds.filter((x) => x !== id);
      renderSongPickersUI();
    },
    "No playlists selected"
  );
}

function updateAlbumArtistBadge() {
  const artistId = document.getElementById("albumArtistId").value.trim();
  const artistObj = state.artists.find((a) => a.id === artistId);
  document.getElementById("albumArtistBadge").textContent = artistObj
    ? `${artistObj.name} (${artistObj.id})`
    : (artistId ? `Custom: ${artistId}` : "No artist linked");
}

function resolveArtistNames(artistIds) {
  const byId = new Map(state.artists.map((a) => [a.id, a.name || a.id]));
  return artistIds.map((id) => byId.get(id)).filter(Boolean);
}

function resolveSongArtistInfo(song) {
  const ids = [];
  if (Array.isArray(song?.artistIds)) {
    song.artistIds.forEach((id) => {
      const clean = typeof id === "string" ? id.trim() : "";
      if (clean && !ids.includes(clean)) ids.push(clean);
    });
  }
  const primaryId = typeof song?.artistId === "string" ? song.artistId.trim() : "";
  if (primaryId && !ids.includes(primaryId)) {
    ids.unshift(primaryId);
  }
  if (ids.length === 0 && typeof song?.artist === "string" && song.artist.trim()) {
    song.artist.split(",").map((n) => n.trim()).filter(Boolean).forEach((name) => {
      const matched = state.artists.find((a) => (a.name || "").toLowerCase() === name.toLowerCase());
      if (matched && !ids.includes(matched.id)) ids.push(matched.id);
    });
  }
  const byId = new Map(state.artists.map((a) => [a.id, a.name || a.id]));
  const names = [...new Set([
    ...ids.map((id) => byId.get(id)).filter(Boolean),
    ...(Array.isArray(song?.artists) ? song.artists.map((s) => String(s).trim()).filter(Boolean) : [])
  ])];
  if (names.length === 0 && typeof song?.artist === "string" && song.artist.trim()) {
    song.artist.split(",").map((s) => s.trim()).filter(Boolean).forEach((n) => names.push(n));
  }
  return { artistIds: ids, artists: names };
}

function resolveGenreNames(genreIds) {
  const byId = new Map(state.genres.map((g) => [g.id, g.name || g.id]));
  return genreIds.map((id) => byId.get(id)).filter(Boolean);
}

function resolveSongGenreInfo(song) {
  const linkedFromGenres = state.genres.filter((g) => Array.isArray(g.songIds) && g.songIds.includes(song.id));
  const ids = [...new Set([...(Array.isArray(song.genreIds) ? song.genreIds : []), ...linkedFromGenres.map((g) => g.id)])];
  const byId = new Map(state.genres.map((g) => [g.id, g.name || g.id]));
  const names = [...new Set([
    ...(Array.isArray(song.genres) ? song.genres : []),
    ...ids.map((id) => byId.get(id)).filter(Boolean)
  ])];
  return { genreIds: ids, genres: names };
}

async function syncGenresCollectionForSongs(songIds, previousIdsBySong, nextGenreIds) {
  const nextSet = new Set(nextGenreIds);
  const ops = [];
  const addByGenre = new Map();
  const removeByGenre = new Map();

  songIds.forEach((sid) => {
    const prevSet = previousIdsBySong.get(sid) || new Set();
    nextSet.forEach((gid) => {
      if (!prevSet.has(gid)) {
        if (!addByGenre.has(gid)) addByGenre.set(gid, []);
        addByGenre.get(gid).push(sid);
      }
    });
    prevSet.forEach((gid) => {
      if (!nextSet.has(gid)) {
        if (!removeByGenre.has(gid)) removeByGenre.set(gid, []);
        removeByGenre.get(gid).push(sid);
      }
    });
  });

  addByGenre.forEach((sids, gid) => {
    if (state.genres.some((g) => g.id === gid)) {
      ops.push((b) => b.update(doc(db, "genres", gid), {
        songIds: arrayUnion(...sids),
        updatedAt: serverTimestamp()
      }));
    }
  });
  removeByGenre.forEach((sids, gid) => {
    if (state.genres.some((g) => g.id === gid)) {
      ops.push((b) => b.update(doc(db, "genres", gid), {
        songIds: arrayRemove(...sids),
        updatedAt: serverTimestamp()
      }));
    }
  });
  if (ops.length > 0) await commitBatches(ops);
}

async function syncPlaylistsCollectionForSong(songId, prevPlaylistIds, nextPlaylistIds) {
  const prevSet = new Set(prevPlaylistIds);
  const nextSet = new Set(nextPlaylistIds);
  const ops = [];
  nextSet.forEach((pid) => {
    if (!prevSet.has(pid) && state.playlists.some((p) => p.id === pid)) {
      ops.push((b) => b.update(doc(db, "curatedPlaylists", pid), {
        songIds: arrayUnion(songId),
        updatedAt: serverTimestamp()
      }));
    }
  });
  prevSet.forEach((pid) => {
    if (!nextSet.has(pid) && state.playlists.some((p) => p.id === pid)) {
      ops.push((b) => b.update(doc(db, "curatedPlaylists", pid), {
        songIds: arrayRemove(songId),
        updatedAt: serverTimestamp()
      }));
    }
  });
  if (ops.length > 0) await commitBatches(ops);
}

// ==================== SONGS CRUD & BATCH ====================
window.clearSongAlbumSelection = () => {
  document.getElementById("songAlbum").value = "Single";
  document.getElementById("songAlbumId").value = "alb_single";
  renderSongPickersUI();
};

window.syncSongAlbumId = () => {
  const title = document.getElementById("songAlbum").value.trim();
  const matched = state.albums.find((a) => a.title.toLowerCase() === title.toLowerCase());
  document.getElementById("songAlbumId").value = matched ? matched.id : (title ? slug(title, "alb") : "alb_single");
  renderSongPickersUI();
};

function buildSongPayloadFromForm(isUpdate) {
  const title = document.getElementById("songTitle").value.trim();
  const artistIds = [...state.songArtistIds].slice(0, 20);
  const artists = resolveArtistNames(artistIds);
  const artist = artists.join(", ").slice(0, 200);
  const artistId = (artistIds[0] || "").slice(0, 100);
  const album = document.getElementById("songAlbum").value.trim() || "Single";
  const albumId = (document.getElementById("songAlbumId").value.trim() || slug(album, "alb")).slice(0, 100);
  const durationSec = parseInt(document.getElementById("songDuration").value, 10) || 0;
  const bitrateKbps = parseInt(document.getElementById("songBitrate").value, 10) || 320;
  const parsedRelease = parseDateInputEl("songReleaseDate", "Release Date");
  const audioUrl = document.getElementById("songAudioUrl").value.trim();
  const coverUrl = document.getElementById("songCoverUrl").value.trim();
  const lyrics = document.getElementById("songLyrics").value.trim() || null;
  const isLossless = document.getElementById("songIsLossless").checked;
  const genreIds = [...state.songGenreIds].slice(0, 20);
  const genres = resolveGenreNames(genreIds);

  if (!title || artistIds.length === 0 || !artist || durationSec <= 0 || !/^https?:\/\//.test(audioUrl)) {
    throw new Error("Provide valid title, at least one artist, duration > 0, and http(s) audio URL.");
  }
  if (coverUrl && !/^https?:\/\//.test(coverUrl)) {
    throw new Error("Cover URL must be empty or start with http(s)://");
  }

  const payload = {
    title,
    artist,
    artistId,
    artistIds,
    artists,
    album,
    albumId,
    durationSec,
    audioUrl,
    coverUrl,
    isLossless,
    bitrateKbps,
    lyrics,
    genreIds,
    genres,
    releaseDate: parsedRelease ? Timestamp.fromDate(parsedRelease) : null,
    updatedAt: serverTimestamp()
  };
  if (!isUpdate) {
    payload.playCount = 0;
    payload.createdAt = serverTimestamp();
  }
  return payload;
}

window.saveSong = async () => {
  if (!requireDb()) return;
  const isEdit = Boolean(state.editing.songId);
  try {
    const payload = buildSongPayloadFromForm(isEdit);
    const songId = isEdit ? state.editing.songId : makeId("s");
    const prevGenreIds = isEdit
      ? new Set(resolveSongGenreInfo(state.songs.find((x) => x.id === songId) || { id: songId }).genreIds)
      : new Set();
    const prevPlaylistIds = isEdit
      ? state.playlists.filter((p) => Array.isArray(p.songIds) && p.songIds.includes(songId)).map((p) => p.id)
      : [];
    if (isEdit) {
      await updateDoc(doc(db, "songs", songId), payload);
    } else {
      await setDoc(doc(db, "songs", songId), payload);
    }
    await syncGenresCollectionForSongs([songId], new Map([[songId, prevGenreIds]]), payload.genreIds);
    await syncPlaylistsCollectionForSong(songId, prevPlaylistIds, state.songPlaylistIds);
    window.resetSongForm();
    await window.refreshAllData({ rethrowOnError: true });
    setStatus("songStatus", (isEdit ? "Updated song " : "Published song ") + songId);
  } catch (e) {
    reportStatusError("songStatus", "Song save failed", e);
  }
};

window.editSong = (songId) => {
  const s = state.songs.find((x) => x.id === songId);
  if (!s) return;
  state.editing.songId = s.id;
  document.getElementById("songFormTitle").textContent = "Edit Song: " + s.id;
  document.getElementById("songSubmitBtn").textContent = "Update Song";
  document.getElementById("songCancelEditBtn").style.display = "inline-block";

  document.getElementById("songTitle").value = s.title || "";
  document.getElementById("songAlbum").value = s.album || "";
  document.getElementById("songAlbumId").value = s.albumId || "";
  document.getElementById("songDuration").value = s.durationSec ?? 210;
  document.getElementById("songBitrate").value = s.bitrateKbps ?? 320;
  document.getElementById("songReleaseDate").value = formatDateInput(s.releaseDate);
  document.getElementById("songAudioUrl").value = s.audioUrl || "";
  document.getElementById("songCoverUrl").value = s.coverUrl || "";
  document.getElementById("songLyrics").value = s.lyrics || "";
  document.getElementById("songIsLossless").checked = Boolean(s.isLossless);
  state.songArtistIds = resolveSongArtistInfo(s).artistIds;
  state.songGenreIds = resolveSongGenreInfo(s).genreIds;
  state.songPlaylistIds = state.playlists.filter((p) => Array.isArray(p.songIds) && p.songIds.includes(s.id)).map((p) => p.id);
  renderSongPickersUI();
  window.switchTab("songs");
  window.scrollTo({ top: 0, behavior: "smooth" });
};

window.resetSongForm = () => {
  state.editing.songId = null;
  document.getElementById("songFormTitle").textContent = "Create Song";
  document.getElementById("songSubmitBtn").textContent = "Publish Song";
  document.getElementById("songCancelEditBtn").style.display = "none";
  ["songTitle", "songAlbum", "songAlbumId", "songReleaseDate", "songAudioUrl", "songCoverUrl", "songLyrics"].forEach((id) => {
    document.getElementById(id).value = "";
  });
  document.getElementById("songDuration").value = "210";
  document.getElementById("songBitrate").value = "320";
  document.getElementById("songIsLossless").checked = false;
  state.songArtistIds = [];
  state.songGenreIds = [];
  state.songPlaylistIds = [];
  renderSongPickersUI();
};

window.deleteSong = async (songId) => {
  if (!requireDb()) return;
  if (!confirm(`Delete song ${songId}?`)) return;
  try {
    await deleteDoc(doc(db, "songs", songId));
    const cleanupOps = [];
    state.genres.forEach((g) => {
      if (Array.isArray(g.songIds) && g.songIds.includes(songId)) {
        cleanupOps.push((b) => b.update(doc(db, "genres", g.id), { songIds: arrayRemove(songId), updatedAt: serverTimestamp() }));
      }
    });
    state.playlists.forEach((p) => {
      if (Array.isArray(p.songIds) && p.songIds.includes(songId)) {
        cleanupOps.push((b) => b.update(doc(db, "curatedPlaylists", p.id), { songIds: arrayRemove(songId), updatedAt: serverTimestamp() }));
      }
    });
    if (cleanupOps.length > 0) await commitBatches(cleanupOps);
    setStatus("songStatus", "Deleted song " + songId);
    await window.refreshAllData();
  } catch (e) {
    setStatus("songStatus", "Delete failed: " + e.message, true);
  }
};

window.fillSampleBatchSongs = () => {
  document.getElementById("batchSongsJson").value = JSON.stringify([
    {
      title: "Sample Track 1",
      artist: "Aurora Waves",
      album: "Neon Odyssey",
      durationSec: 195,
      audioUrl: "https://res.cloudinary.com/demo/video/upload/sample1.mp3",
      coverUrl: "",
      isLossless: false,
      bitrateKbps: 320,
      releaseDate: "2026-11-29T12:00:00Z"
    },
    {
      title: "Sample Track 2",
      artist: "Aurora Waves",
      album: "Neon Odyssey",
      durationSec: 215,
      audioUrl: "https://res.cloudinary.com/demo/video/upload/sample2.mp3"
    }
  ], null, 2);
};

window.batchCreateSongs = async () => {
  if (!requireDb()) return;
  try {
    const items = JSON.parse(document.getElementById("batchSongsJson").value.trim());
    if (!Array.isArray(items) || items.length === 0) {
      throw new Error("JSON must be a non-empty array.");
    }

    const artistById = new Map(state.artists.map((a) => [a.id, a.name]));
    const artistByName = new Map(state.artists.map((a) => [(a.name || "").toLowerCase(), a]));
    const genreById = new Map(state.genres.map((g) => [g.id, g.name]));
    const genreByName = new Map(state.genres.map((g) => [(g.name || "").toLowerCase(), g]));
    const genreAdditions = new Map();

    const ops = items.map((item, idx) => {
      const title = String(item.title || "").trim();
      const rawArtistIds = Array.isArray(item.artistIds)
        ? item.artistIds.map((x) => String(x).trim()).filter(Boolean)
        : (item.artistId ? [String(item.artistId).trim()] : []);
      const rawArtistNames = Array.isArray(item.artists)
        ? item.artists.map((x) => String(x).trim()).filter(Boolean)
        : String(item.artist || "").split(",").map((x) => x.trim()).filter(Boolean);
      const resolvedArtistIds = [...new Set([
        ...rawArtistIds.filter((aid) => artistById.has(aid)),
        ...rawArtistNames.map((an) => artistByName.get(an.toLowerCase())?.id).filter(Boolean),
        ...rawArtistIds
      ])].slice(0, 20);
      const resolvedArtistNames = [...new Set([
        ...resolvedArtistIds.map((aid) => artistById.get(aid)).filter(Boolean),
        ...rawArtistNames
      ])].slice(0, 20);
      const artist = resolvedArtistNames.join(", ").slice(0, 200);
      const primaryArtistId = String(resolvedArtistIds[0] || (artist ? slug(artist, "art") : "")).slice(0, 100);
      const album = String(item.album || "Single").trim() || "Single";
      const durationSec = parseInt(item.durationSec, 10) || 0;
      const audioUrl = String(item.audioUrl || "").trim();
      const coverUrl = String(item.coverUrl || "").trim();
      if (!title || !artist || durationSec <= 0 || !/^https?:\/\//.test(audioUrl)) {
        throw new Error(`Item #${idx + 1} missing valid title, artist, durationSec > 0, or audioUrl.`);
      }
      if (coverUrl && !/^https?:\/\//.test(coverUrl)) {
        throw new Error(`Item #${idx + 1} has invalid coverUrl.`);
      }
      let releaseTs = null;
      if (item.releaseDate) {
        const d = parseDateString(item.releaseDate, `Item #${idx + 1} releaseDate`);
        releaseTs = Timestamp.fromDate(d);
      }
      const id = (item.id && String(item.id).trim()) || `${makeId("s")}_${idx}`;
      const rawIds = Array.isArray(item.genreIds) ? item.genreIds.map(String) : [];
      const rawNames = Array.isArray(item.genres) ? item.genres.map(String) : [];
      const resolvedIds = [...new Set([
        ...rawIds.filter((gid) => genreById.has(gid)),
        ...rawNames.map((gn) => genreByName.get(gn.toLowerCase())?.id).filter(Boolean)
      ])].slice(0, 20);
      const resolvedNames = [...new Set([
        ...resolvedIds.map((gid) => genreById.get(gid)).filter(Boolean),
        ...rawNames.map((s) => s.trim()).filter(Boolean)
      ])].slice(0, 20);

      resolvedIds.forEach((gid) => {
        if (!genreAdditions.has(gid)) genreAdditions.set(gid, []);
        genreAdditions.get(gid).push(id);
      });

      return (batch) => batch.set(doc(db, "songs", id), {
        title,
        artist,
        artistId: primaryArtistId,
        artistIds: resolvedArtistIds,
        artists: resolvedArtistNames,
        album,
        albumId: String(item.albumId || slug(album, "alb")).slice(0, 100),
        durationSec,
        audioUrl,
        coverUrl,
        isLossless: Boolean(item.isLossless),
        bitrateKbps: Number.isInteger(item.bitrateKbps) ? item.bitrateKbps : 320,
        lyrics: item.lyrics ? String(item.lyrics) : null,
        playCount: Number.isInteger(item.playCount) ? item.playCount : 0,
        genreIds: resolvedIds,
        genres: resolvedNames,
        releaseDate: releaseTs,
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp()
      });
    });

    genreAdditions.forEach((sids, gid) => {
      ops.push((b) => b.update(doc(db, "genres", gid), {
        songIds: arrayUnion(...sids),
        updatedAt: serverTimestamp()
      }));
    });

    await commitBatches(ops);
    setStatus("batchSongStatus", `Created ${items.length} songs successfully.`);
    document.getElementById("batchSongsJson").value = "";
    await window.refreshAllData();
  } catch (e) {
    setStatus("batchSongStatus", "Batch create failed: " + e.message, true);
  }
};

function getFilteredSongsTableRows() {
  const q = (document.getElementById("songsSearchInput")?.value || "").trim().toLowerCase();
  const genreIdFilter = document.getElementById("songsGenreFilter")?.value || "";
  return state.songs.filter((s) => {
    const info = resolveSongGenreInfo(s);
    const artistInfo = resolveSongArtistInfo(s);
    if (genreIdFilter && !info.genreIds.includes(genreIdFilter)) return false;
    if (!q) return true;
    return (s.title || "").toLowerCase().includes(q) ||
      (s.artist || "").toLowerCase().includes(q) ||
      artistInfo.artists.some((a) => a.toLowerCase().includes(q)) ||
      (s.album || "").toLowerCase().includes(q) ||
      info.genres.some((g) => g.toLowerCase().includes(q));
  });
}

function renderSongsTable() {
  const filteredSongs = getFilteredSongsTableRows();
  document.getElementById("songsCount").textContent = `${filteredSongs.length}/${state.songs.length}`;
  const tbody = document.getElementById("songsBody");
  tbody.innerHTML = "";
  filteredSongs.forEach((s) => {
    const tr = document.createElement("tr");

    const cbTd = document.createElement("td");
    const cb = document.createElement("input");
    cb.type = "checkbox";
    cb.checked = state.selectedSongIds.has(s.id);
    cb.onchange = () => {
      if (cb.checked) state.selectedSongIds.add(s.id);
      else state.selectedSongIds.delete(s.id);
      updateBulkBar();
    };
    cbTd.appendChild(cb);
    tr.appendChild(cbTd);

    const releaseText = formatDisplayDate(s.releaseDate);
    const artistInfo = resolveSongArtistInfo(s);
    const genreInfo = resolveSongGenreInfo(s);

    tr.appendChild(makeCell(s.id));
    tr.appendChild(makeCell(s.title || ""));
    tr.appendChild(makeCell(artistInfo.artists.length ? artistInfo.artists.join(", ") : (s.artist || "")));
    tr.appendChild(makeCell(s.album || ""));
    tr.appendChild(makeCell(genreInfo.genres.length ? genreInfo.genres.join(", ") : "—"));
    tr.appendChild(makeCell(`${s.durationSec ?? 0}s`));
    tr.appendChild(makeCell(releaseText));

    const actTd = document.createElement("td");
    actTd.className = "actions-cell";
    actTd.appendChild(makeBtn("Edit", "ghost sm", () => window.editSong(s.id)));
    actTd.appendChild(makeBtn("Delete", "danger sm", () => window.deleteSong(s.id)));
    tr.appendChild(actTd);

    tbody.appendChild(tr);
  });
}

window.toggleSelectAllSongs = (checked) => {
  state.selectedSongIds = checked ? new Set(state.songs.map((s) => s.id)) : new Set();
  renderSongsTable();
  updateBulkBar();
};

window.clearSongSelection = () => {
  state.selectedSongIds.clear();
  document.getElementById("selectAllSongsCb").checked = false;
  renderSongsTable();
  updateBulkBar();
};

function updateBulkBar() {
  const count = state.selectedSongIds.size;
  document.getElementById("songsSelectedCount").textContent = String(count);
  document.getElementById("songsBulkBar").classList.toggle("visible", count > 0);
  document.getElementById("selectAllSongsCb").checked = state.songs.length > 0 && count === state.songs.length;
}

window.populateBulkTargetOptions = () => {
  const type = document.getElementById("bulkAssignType").value;
  const sel = document.getElementById("bulkTargetId");
  sel.innerHTML = "";
  const listMap = {
    artist: state.artists.map((x) => ({ id: x.id, label: x.name })),
    album: state.albums.map((x) => ({ id: x.id, label: x.title })),
    playlist: state.playlists.map((x) => ({ id: x.id, label: x.name })),
    genre: state.genres.map((x) => ({ id: x.id, label: x.name }))
  };
  const items = listMap[type] || [];
  if (items.length === 0) {
    const opt = document.createElement("option");
    opt.value = "";
    opt.textContent = "-- No items yet --";
    sel.appendChild(opt);
    return;
  }
  items.forEach((it) => {
    const opt = document.createElement("option");
    opt.value = it.id;
    opt.textContent = `${it.label} (${it.id})`;
    sel.appendChild(opt);
  });
};

window.bulkAssignSelectedSongs = async () => {
  if (!requireDb() || state.selectedSongIds.size === 0) return;
  const type = document.getElementById("bulkAssignType").value;
  const targetId = document.getElementById("bulkTargetId").value;
  if (!targetId) return alert("Please create/select a target first.");
  const selected = [...state.selectedSongIds];

  try {
    if (type === "artist") {
      const artist = state.artists.find((a) => a.id === targetId);
      await commitBatches(selected.map((sid) => {
        const song = state.songs.find((s) => s.id === sid) || { id: sid };
        const info = resolveSongArtistInfo(song);
        const nextIds = [...new Set([...info.artistIds, artist.id])].slice(0, 20);
        const nextNames = [...new Set([...resolveArtistNames(nextIds), artist.name])].slice(0, 20);
        return (b) => b.update(doc(db, "songs", sid), {
          artistIds: nextIds,
          artists: nextNames,
          artistId: nextIds[0] || artist.id,
          artist: nextNames.join(", ").slice(0, 200),
          updatedAt: serverTimestamp()
        });
      }));
    } else if (type === "album") {
      const album = state.albums.find((a) => a.id === targetId);
      const ops = selected.map((sid) => (b) => b.update(doc(db, "songs", sid), {
        albumId: album.id,
        album: album.title,
        updatedAt: serverTimestamp()
      }));
      await commitBatches(ops);
      await recalculateAlbumStats(album.id, selected);
    } else if (type === "playlist") {
      const pl = state.playlists.find((p) => p.id === targetId);
      const merged = [...new Set([...(pl.songIds || []), ...selected])].slice(0, 500);
      await updateDoc(doc(db, "curatedPlaylists", pl.id), { songIds: merged, updatedAt: serverTimestamp() });
    } else if (type === "genre") {
      const genre = state.genres.find((g) => g.id === targetId);
      const merged = [...new Set([...(genre.songIds || []), ...selected])].slice(0, 500);
      const ops = [
        (b) => b.update(doc(db, "genres", genre.id), { songIds: merged, updatedAt: serverTimestamp() })
      ];
      selected.forEach((sid) => {
        const song = state.songs.find((s) => s.id === sid);
        const info = resolveSongGenreInfo(song || { id: sid });
        const nextIds = [...new Set([...info.genreIds, genre.id])].slice(0, 20);
        const nextNames = [...new Set([...info.genres, genre.name])].slice(0, 20);
        ops.push((b) => b.update(doc(db, "songs", sid), {
          genreIds: nextIds,
          genres: nextNames,
          updatedAt: serverTimestamp()
        }));
      });
      await commitBatches(ops);
    }
    setStatus("songStatus", `Assigned ${selected.length} songs to ${type} (${targetId}).`);
    await window.refreshAllData();
  } catch (e) {
    setStatus("songStatus", "Bulk assign failed: " + e.message, true);
  }
};

window.openBatchEditSongsModal = () => {
  if (state.selectedSongIds.size === 0) return;
  document.getElementById("batchEditModalTitle").textContent = `Batch Edit ${state.selectedSongIds.size} Song(s)`;
  ["batchEditAlbum", "batchEditBitrate", "batchEditLossless", "batchEditReleaseDate"].forEach((id) => {
    document.getElementById(id).value = "";
  });
  document.getElementById("batchEditUpdateArtists").checked = false;
  document.getElementById("batchEditUpdateGenres").checked = false;
  state.batchEditArtistIds = [];
  state.batchEditGenreIds = [];
  renderBatchEditArtistsUI();
  renderBatchEditGenresUI();
  setStatus("batchEditModalStatus", "");
  document.getElementById("batchEditModalBackdrop").classList.add("open");
};

function renderBatchEditArtistsUI() {
  renderSelectedChips(
    "batchEditArtistsChips",
    state.artists,
    state.batchEditArtistIds,
    (id) => {
      state.batchEditArtistIds = state.batchEditArtistIds.filter((x) => x !== id);
      renderBatchEditArtistsUI();
    },
    "No artists selected"
  );
}

function renderBatchEditGenresUI() {
  renderSelectedChips(
    "batchEditGenresChips",
    state.genres,
    state.batchEditGenreIds,
    (id) => {
      state.batchEditGenreIds = state.batchEditGenreIds.filter((x) => x !== id);
      renderBatchEditGenresUI();
    },
    "No genres selected"
  );
}

window.closeBatchEditSongsModal = () => {
  document.getElementById("batchEditModalBackdrop").classList.remove("open");
};

window.applyBatchEditSongs = async () => {
  if (!requireDb() || state.selectedSongIds.size === 0) return;
  try {
    const album = document.getElementById("batchEditAlbum").value.trim();
    const bitrateRaw = document.getElementById("batchEditBitrate").value.trim();
    const losslessRaw = document.getElementById("batchEditLossless").value;
    const parsedRelease = parseDateInputEl("batchEditReleaseDate", "Release Date");
    const updateArtists = document.getElementById("batchEditUpdateArtists").checked;
    const selectedArtistIds = [...state.batchEditArtistIds].slice(0, 20);
    const updateGenres = document.getElementById("batchEditUpdateGenres").checked;
    const selectedGenreIds = [...state.batchEditGenreIds].slice(0, 20);

    const patch = { updatedAt: serverTimestamp() };
    if (updateArtists) {
      if (selectedArtistIds.length === 0) {
        throw new Error("Please select at least one artist when Update Artists is checked.");
      }
      const artistNames = resolveArtistNames(selectedArtistIds);
      patch.artistIds = selectedArtistIds;
      patch.artists = artistNames;
      patch.artistId = selectedArtistIds[0];
      patch.artist = artistNames.join(", ").slice(0, 200);
    }
    if (album) {
      patch.album = album;
      const matchedAlbum = state.albums.find((a) => a.title.toLowerCase() === album.toLowerCase());
      patch.albumId = matchedAlbum ? matchedAlbum.id : slug(album, "alb");
    }
    if (bitrateRaw !== "") {
      const br = parseInt(bitrateRaw, 10);
      if (Number.isNaN(br) || br < 0 || br > 10000) throw new Error("Bitrate must be 0..10000.");
      patch.bitrateKbps = br;
    }
    if (losslessRaw === "true" || losslessRaw === "false") {
      patch.isLossless = losslessRaw === "true";
    }
    if (parsedRelease) {
      patch.releaseDate = Timestamp.fromDate(parsedRelease);
    }
    if (updateGenres) {
      patch.genreIds = selectedGenreIds;
      patch.genres = resolveGenreNames(selectedGenreIds);
    }

    if (Object.keys(patch).length === 1) {
      throw new Error("Please specify at least one field to update.");
    }

    const selected = [...state.selectedSongIds];
    const prevMap = new Map(selected.map((sid) => {
      const song = state.songs.find((x) => x.id === sid) || { id: sid };
      return [sid, new Set(resolveSongGenreInfo(song).genreIds)];
    }));

    await commitBatches(selected.map((sid) => (b) => b.update(doc(db, "songs", sid), patch)));
    if (updateGenres) {
      await syncGenresCollectionForSongs(selected, prevMap, selectedGenreIds);
    }
    window.closeBatchEditSongsModal();
    await window.refreshAllData({ rethrowOnError: true });
    setStatus("songStatus", `Batch updated ${selected.length} songs.`);
  } catch (e) {
    reportStatusError("batchEditModalStatus", "Batch edit failed", e);
  }
};

window.bulkDeleteSelectedSongs = async () => {
  if (!requireDb() || state.selectedSongIds.size === 0) return;
  const selected = [...state.selectedSongIds];
  const count = selected.length;
  if (!confirm(`Delete ${count} selected song(s)?`)) return;
  try {
    const ops = selected.map((sid) => (b) => b.delete(doc(db, "songs", sid)));
    state.genres.forEach((g) => {
      const toRemove = selected.filter((sid) => Array.isArray(g.songIds) && g.songIds.includes(sid));
      if (toRemove.length > 0) {
        ops.push((b) => b.update(doc(db, "genres", g.id), { songIds: arrayRemove(...toRemove), updatedAt: serverTimestamp() }));
      }
    });
    state.playlists.forEach((p) => {
      const toRemove = selected.filter((sid) => Array.isArray(p.songIds) && p.songIds.includes(sid));
      if (toRemove.length > 0) {
        ops.push((b) => b.update(doc(db, "curatedPlaylists", p.id), { songIds: arrayRemove(...toRemove), updatedAt: serverTimestamp() }));
      }
    });
    await commitBatches(ops);
    state.selectedSongIds.clear();
    setStatus("songStatus", `Deleted ${count} songs.`);
    await window.refreshAllData();
  } catch (e) {
    setStatus("songStatus", "Bulk delete failed: " + e.message, true);
  }
};

// ==================== ARTISTS CRUD ====================
window.saveArtist = async () => {
  if (!requireDb()) return;
  const name = document.getElementById("artistName").value.trim();
  const bio = document.getElementById("artistBio").value.trim();
  const imageUrl = document.getElementById("artistImageUrl").value.trim();
  const monthlyListeners = document.getElementById("artistListeners").value.trim() || "0";
  const isVerified = document.getElementById("artistVerified").checked;

  if (!name) return setStatus("artistStatus", "Artist name is required.", true);
  if (imageUrl && !/^https?:\/\//.test(imageUrl)) return setStatus("artistStatus", "Invalid image URL.", true);

  try {
    const isEdit = Boolean(state.editing.artistId);
    const payload = {
      name,
      bio,
      imageUrl,
      monthlyListeners,
      monthlyListenersCount: parseMonthlyListenersCount(monthlyListeners),
      monthlyListenersMonth: getCurrentUtcYearMonth(),
      isVerified,
      updatedAt: serverTimestamp()
    };
    if (isEdit) {
      await updateDoc(doc(db, "artists", state.editing.artistId), payload);
      setStatus("artistStatus", "Updated artist " + state.editing.artistId);
    } else {
      const id = makeId("art");
      payload.createdAt = serverTimestamp();
      await setDoc(doc(db, "artists", id), payload);
      setStatus("artistStatus", "Created artist " + id);
    }
    window.resetArtistForm();
    await window.refreshAllData();
  } catch (e) {
    setStatus("artistStatus", "Artist save failed: " + e.message, true);
  }
};

window.editArtist = (id) => {
  const a = state.artists.find((x) => x.id === id);
  if (!a) return;
  state.editing.artistId = a.id;
  document.getElementById("artistFormTitle").textContent = "Edit Artist: " + a.id;
  document.getElementById("artistSubmitBtn").textContent = "Update Artist";
  document.getElementById("artistCancelBtn").style.display = "inline-block";
  document.getElementById("artistName").value = a.name || "";
  document.getElementById("artistBio").value = a.bio || "";
  document.getElementById("artistImageUrl").value = a.imageUrl || "";
  document.getElementById("artistListeners").value = a.monthlyListeners || "0";
  document.getElementById("artistVerified").checked = Boolean(a.isVerified);
};

window.resetArtistForm = () => {
  state.editing.artistId = null;
  document.getElementById("artistFormTitle").textContent = "Create Artist";
  document.getElementById("artistSubmitBtn").textContent = "Save Artist";
  document.getElementById("artistCancelBtn").style.display = "none";
  document.getElementById("artistName").value = "";
  document.getElementById("artistBio").value = "";
  document.getElementById("artistImageUrl").value = "";
  document.getElementById("artistListeners").value = "0";
  document.getElementById("artistVerified").checked = true;
};

window.deleteArtist = async (id) => {
  if (!requireDb() || !confirm(`Delete artist ${id}?`)) return;
  try {
    await deleteDoc(doc(db, "artists", id));
    setStatus("artistStatus", "Deleted artist " + id);
    await window.refreshAllData();
  } catch (e) {
    setStatus("artistStatus", "Delete failed: " + e.message, true);
  }
};

function renderArtistsTable() {
  document.getElementById("artistsCount").textContent = String(state.artists.length);
  const tbody = document.getElementById("artistsBody");
  tbody.innerHTML = "";
  state.artists.forEach((a) => {
    const assignedCount = state.songs.filter((s) => resolveSongArtistInfo(s).artistIds.includes(a.id)).length;
    const tr = document.createElement("tr");
    tr.appendChild(makeCell(a.id));
    tr.appendChild(makeCell(a.name || ""));
    tr.appendChild(makeCell(a.monthlyListeners || "0"));
    tr.appendChild(makeCell(a.isVerified ? "Yes" : "No"));
    tr.appendChild(makeCell(`${assignedCount} song(s)`));
    const act = document.createElement("td");
    act.className = "actions-cell";
    act.appendChild(makeBtn("Assign Songs", "secondary sm", () => openAssignModal("artist", a.id, a.name)));
    act.appendChild(makeBtn("Edit", "ghost sm", () => window.editArtist(a.id)));
    act.appendChild(makeBtn("Delete", "danger sm", () => window.deleteArtist(a.id)));
    tr.appendChild(act);
    tbody.appendChild(tr);
  });
}

// ==================== GENRES CRUD ====================
window.saveGenre = async () => {
  if (!requireDb()) return;
  const name = document.getElementById("genreName").value.trim();
  const description = document.getElementById("genreDescription").value.trim();
  const coverUrl = document.getElementById("genreCoverUrl").value.trim();

  if (!name) return setStatus("genreStatus", "Genre name is required.", true);
  if (coverUrl && !/^https?:\/\//.test(coverUrl)) return setStatus("genreStatus", "Invalid cover URL.", true);

  try {
    const isEdit = Boolean(state.editing.genreId);
    if (isEdit) {
      const gid = state.editing.genreId;
      const prevGenre = state.genres.find((g) => g.id === gid);
      await updateDoc(doc(db, "genres", gid), {
        name, description, coverUrl, updatedAt: serverTimestamp()
      });
      if (prevGenre && prevGenre.name !== name) {
        const ops = [];
        state.songs.forEach((s) => {
          const info = resolveSongGenreInfo(s);
          if (info.genreIds.includes(gid)) {
            const updatedNames = info.genreIds.map((id) => (id === gid ? name : (state.genres.find((g) => g.id === id)?.name || ""))).filter(Boolean);
            ops.push((b) => b.update(doc(db, "songs", s.id), {
              genreIds: info.genreIds,
              genres: [...new Set(updatedNames)],
              updatedAt: serverTimestamp()
            }));
          }
        });
        if (ops.length > 0) await commitBatches(ops);
      }
      setStatus("genreStatus", "Updated genre " + gid);
    } else {
      const id = makeId("gen");
      await setDoc(doc(db, "genres", id), {
        name, description, coverUrl, songIds: [],
        createdAt: serverTimestamp(), updatedAt: serverTimestamp()
      });
      setStatus("genreStatus", "Created genre " + id);
    }
    window.resetGenreForm();
    await window.refreshAllData();
  } catch (e) {
    setStatus("genreStatus", "Genre save failed (ensure firestore.rules includes genres): " + e.message, true);
  }
};

window.editGenre = (id) => {
  const g = state.genres.find((x) => x.id === id);
  if (!g) return;
  state.editing.genreId = g.id;
  document.getElementById("genreFormTitle").textContent = "Edit Genre: " + g.id;
  document.getElementById("genreSubmitBtn").textContent = "Update Genre";
  document.getElementById("genreCancelBtn").style.display = "inline-block";
  document.getElementById("genreName").value = g.name || "";
  document.getElementById("genreDescription").value = g.description || "";
  document.getElementById("genreCoverUrl").value = g.coverUrl || "";
};

window.resetGenreForm = () => {
  state.editing.genreId = null;
  document.getElementById("genreFormTitle").textContent = "Create Genre (Thể loại)";
  document.getElementById("genreSubmitBtn").textContent = "Save Genre";
  document.getElementById("genreCancelBtn").style.display = "none";
  document.getElementById("genreName").value = "";
  document.getElementById("genreDescription").value = "";
  document.getElementById("genreCoverUrl").value = "";
};

window.deleteGenre = async (id) => {
  if (!requireDb() || !confirm(`Delete genre ${id}?`)) return;
  try {
    const ops = [(b) => b.delete(doc(db, "genres", id))];
    state.songs.forEach((s) => {
      const info = resolveSongGenreInfo(s);
      if (info.genreIds.includes(id)) {
        const nextIds = info.genreIds.filter((gid) => gid !== id);
        const nextNames = resolveGenreNames(nextIds);
        ops.push((b) => b.update(doc(db, "songs", s.id), {
          genreIds: nextIds,
          genres: nextNames,
          updatedAt: serverTimestamp()
        }));
      }
    });
    await commitBatches(ops);
    setStatus("genreStatus", "Deleted genre " + id);
    await window.refreshAllData();
  } catch (e) {
    setStatus("genreStatus", "Delete failed: " + e.message, true);
  }
};

function renderGenresTable() {
  document.getElementById("genresCount").textContent = String(state.genres.length);
  const tbody = document.getElementById("genresBody");
  tbody.innerHTML = "";
  state.genres.forEach((g) => {
    const count = Array.isArray(g.songIds) ? g.songIds.length : 0;
    const tr = document.createElement("tr");
    tr.appendChild(makeCell(g.id));
    tr.appendChild(makeCell(g.name || ""));
    tr.appendChild(makeCell((g.description || "").slice(0, 60)));
    tr.appendChild(makeCell(`${count} song(s)`));
    const act = document.createElement("td");
    act.className = "actions-cell";
    act.appendChild(makeBtn("Assign Songs", "secondary sm", () => openAssignModal("genre", g.id, g.name)));
    act.appendChild(makeBtn("Edit", "ghost sm", () => window.editGenre(g.id)));
    act.appendChild(makeBtn("Delete", "danger sm", () => window.deleteGenre(g.id)));
    tr.appendChild(act);
    tbody.appendChild(tr);
  });
}

// ==================== ALBUMS CRUD ====================
window.syncAlbumArtistId = () => {
  const name = document.getElementById("albumArtist").value.trim();
  const matched = state.artists.find((a) => a.name.toLowerCase() === name.toLowerCase());
  document.getElementById("albumArtistId").value = matched ? matched.id : (name ? slug(name, "art") : "");
  updateAlbumArtistBadge();
};

window.saveAlbum = async () => {
  if (!requireDb()) return;
  const title = document.getElementById("albumTitle").value.trim();
  const artist = document.getElementById("albumArtist").value.trim();
  const artistId = (document.getElementById("albumArtistId").value.trim() || slug(artist, "art")).slice(0, 100);
  const releaseYear = parseInt(document.getElementById("albumYear").value, 10) || 2026;
  const recordLabel = document.getElementById("albumLabel").value.trim() || "Melodia Records";
  const coverUrl = document.getElementById("albumCoverUrl").value.trim();

  if (!title || !artist) return setStatus("albumStatus", "Title and Artist are required.", true);
  if (releaseYear < 1900 || releaseYear > 2100) return setStatus("albumStatus", "Release year must be 1900..2100.", true);
  if (coverUrl && !/^https?:\/\//.test(coverUrl)) return setStatus("albumStatus", "Invalid cover URL.", true);

  try {
    const isEdit = Boolean(state.editing.albumId);
    if (isEdit) {
      await updateDoc(doc(db, "albums", state.editing.albumId), {
        title, artist, artistId, coverUrl, releaseYear, recordLabel, updatedAt: serverTimestamp()
      });
      setStatus("albumStatus", "Updated album " + state.editing.albumId);
    } else {
      const id = makeId("alb");
      await setDoc(doc(db, "albums", id), {
        title, artist, artistId, coverUrl, releaseYear,
        trackCount: 0, durationSec: 0, recordLabel,
        createdAt: serverTimestamp(), updatedAt: serverTimestamp()
      });
      setStatus("albumStatus", "Created album " + id);
    }
    window.resetAlbumForm();
    await window.refreshAllData();
  } catch (e) {
    setStatus("albumStatus", "Album save failed: " + e.message, true);
  }
};

window.editAlbum = (id) => {
  const a = state.albums.find((x) => x.id === id);
  if (!a) return;
  state.editing.albumId = a.id;
  document.getElementById("albumFormTitle").textContent = "Edit Album: " + a.id;
  document.getElementById("albumSubmitBtn").textContent = "Update Album";
  document.getElementById("albumCancelBtn").style.display = "inline-block";
  document.getElementById("albumTitle").value = a.title || "";
  document.getElementById("albumArtist").value = a.artist || "";
  document.getElementById("albumArtistId").value = a.artistId || "";
  updateAlbumArtistBadge();
  document.getElementById("albumYear").value = a.releaseYear ?? 2026;
  document.getElementById("albumLabel").value = a.recordLabel || "";
  document.getElementById("albumCoverUrl").value = a.coverUrl || "";
};

window.resetAlbumForm = () => {
  state.editing.albumId = null;
  document.getElementById("albumFormTitle").textContent = "Create Album";
  document.getElementById("albumSubmitBtn").textContent = "Save Album";
  document.getElementById("albumCancelBtn").style.display = "none";
  ["albumTitle", "albumArtist", "albumArtistId", "albumCoverUrl"].forEach((id) => {
    document.getElementById(id).value = "";
  });
  updateAlbumArtistBadge();
  document.getElementById("albumYear").value = "2026";
  document.getElementById("albumLabel").value = "Melodia Records";
};

window.deleteAlbum = async (id) => {
  if (!requireDb() || !confirm(`Delete album ${id}?`)) return;
  try {
    await deleteDoc(doc(db, "albums", id));
    setStatus("albumStatus", "Deleted album " + id);
    await window.refreshAllData();
  } catch (e) {
    setStatus("albumStatus", "Delete failed: " + e.message, true);
  }
};

async function recalculateAlbumStats(albumId, additionalSongIds = []) {
  const matched = state.songs.filter((s) => s.albumId === albumId || additionalSongIds.includes(s.id));
  const trackCount = matched.length;
  const durationSec = matched.reduce((acc, s) => acc + (parseInt(s.durationSec, 10) || 0), 0);
  await updateDoc(doc(db, "albums", albumId), { trackCount, durationSec, updatedAt: serverTimestamp() });
}

function renderAlbumsTable() {
  document.getElementById("albumsCount").textContent = String(state.albums.length);
  const tbody = document.getElementById("albumsBody");
  tbody.innerHTML = "";
  state.albums.forEach((a) => {
    const assignedCount = state.songs.filter((s) => s.albumId === a.id).length;
    const tr = document.createElement("tr");
    tr.appendChild(makeCell(a.id));
    tr.appendChild(makeCell(a.title || ""));
    tr.appendChild(makeCell(a.artist || ""));
    tr.appendChild(makeCell(String(a.releaseYear || "")));
    tr.appendChild(makeCell(`${assignedCount} song(s)`));
    const act = document.createElement("td");
    act.className = "actions-cell";
    act.appendChild(makeBtn("Assign Songs", "secondary sm", () => openAssignModal("album", a.id, a.title)));
    act.appendChild(makeBtn("Edit", "ghost sm", () => window.editAlbum(a.id)));
    act.appendChild(makeBtn("Delete", "danger sm", () => window.deleteAlbum(a.id)));
    tr.appendChild(act);
    tbody.appendChild(tr);
  });
}

// ==================== PLAYLISTS CRUD ====================
window.savePlaylist = async () => {
  if (!requireDb()) return;
  const name = document.getElementById("playlistName").value.trim();
  const creatorName = document.getElementById("playlistCreator").value.trim();
  const description = document.getElementById("playlistDescription").value.trim();
  const coverUrl = document.getElementById("playlistCoverUrl").value.trim();
  const isPublic = document.getElementById("playlistPublic").checked;
  const isCollaborative = document.getElementById("playlistCollaborative").checked;
  const isAutoSync = document.getElementById("playlistAutoSync").checked;

  if (!name || !creatorName) return setStatus("playlistStatus", "Playlist name and creator are required.", true);
  if (coverUrl && !/^https?:\/\//.test(coverUrl)) return setStatus("playlistStatus", "Invalid cover URL.", true);

  try {
    const isEdit = Boolean(state.editing.playlistId);
    if (isEdit) {
      await updateDoc(doc(db, "curatedPlaylists", state.editing.playlistId), {
        name, description, coverUrl, creatorName, isPublic, isCollaborative, isAutoSync, updatedAt: serverTimestamp()
      });
      setStatus("playlistStatus", "Updated playlist " + state.editing.playlistId);
    } else {
      const id = makeId("pl");
      await setDoc(doc(db, "curatedPlaylists", id), {
        name, description, coverUrl, creatorName, isPublic, isCollaborative, isAutoSync,
        songIds: [], createdAt: serverTimestamp(), updatedAt: serverTimestamp()
      });
      setStatus("playlistStatus", "Created playlist " + id);
    }
    window.resetPlaylistForm();
    await window.refreshAllData();
  } catch (e) {
    setStatus("playlistStatus", "Playlist save failed: " + e.message, true);
  }
};

window.editPlaylist = (id) => {
  const p = state.playlists.find((x) => x.id === id);
  if (!p) return;
  state.editing.playlistId = p.id;
  document.getElementById("playlistFormTitle").textContent = "Edit Playlist: " + p.id;
  document.getElementById("playlistSubmitBtn").textContent = "Update Playlist";
  document.getElementById("playlistCancelBtn").style.display = "inline-block";
  document.getElementById("playlistName").value = p.name || "";
  document.getElementById("playlistCreator").value = p.creatorName || "Melodia Studio";
  document.getElementById("playlistDescription").value = p.description || "";
  document.getElementById("playlistCoverUrl").value = p.coverUrl || "";
  document.getElementById("playlistPublic").checked = Boolean(p.isPublic);
  document.getElementById("playlistCollaborative").checked = Boolean(p.isCollaborative);
  document.getElementById("playlistAutoSync").checked = Boolean(p.isAutoSync);
};

window.resetPlaylistForm = () => {
  state.editing.playlistId = null;
  document.getElementById("playlistFormTitle").textContent = "Create Curated Playlist";
  document.getElementById("playlistSubmitBtn").textContent = "Save Playlist";
  document.getElementById("playlistCancelBtn").style.display = "none";
  document.getElementById("playlistName").value = "";
  document.getElementById("playlistCreator").value = "Melodia Studio";
  document.getElementById("playlistDescription").value = "";
  document.getElementById("playlistCoverUrl").value = "";
  document.getElementById("playlistPublic").checked = true;
  document.getElementById("playlistCollaborative").checked = false;
  document.getElementById("playlistAutoSync").checked = true;
};

window.deletePlaylist = async (id) => {
  if (!requireDb() || !confirm(`Delete playlist ${id}?`)) return;
  try {
    await deleteDoc(doc(db, "curatedPlaylists", id));
    setStatus("playlistStatus", "Deleted playlist " + id);
    await window.refreshAllData();
  } catch (e) {
    setStatus("playlistStatus", "Delete failed: " + e.message, true);
  }
};

function renderPlaylistsTable() {
  document.getElementById("playlistsCount").textContent = String(state.playlists.length);
  const tbody = document.getElementById("playlistsBody");
  tbody.innerHTML = "";
  state.playlists.forEach((p) => {
    const count = Array.isArray(p.songIds) ? p.songIds.length : 0;
    const tr = document.createElement("tr");
    tr.appendChild(makeCell(p.id));
    tr.appendChild(makeCell(p.name || ""));
    tr.appendChild(makeCell(p.creatorName || ""));
    tr.appendChild(makeCell(p.isPublic ? "Public" : "Private"));
    tr.appendChild(makeCell(`${count} song(s)`));
    const act = document.createElement("td");
    act.className = "actions-cell";
    act.appendChild(makeBtn("Assign Songs", "secondary sm", () => openAssignModal("playlist", p.id, p.name)));
    act.appendChild(makeBtn("Edit", "ghost sm", () => window.editPlaylist(p.id)));
    act.appendChild(makeBtn("Delete", "danger sm", () => window.deletePlaylist(p.id)));
    tr.appendChild(act);
    tbody.appendChild(tr);
  });
}

// ==================== SONG ASSIGNMENT MODAL ====================
function openAssignModal(type, targetId, targetLabel) {
  let initialIds = [];
  if (type === "artist") {
    initialIds = state.songs.filter((s) => resolveSongArtistInfo(s).artistIds.includes(targetId)).map((s) => s.id);
  } else if (type === "album") {
    initialIds = state.songs.filter((s) => s.albumId === targetId).map((s) => s.id);
  } else if (type === "playlist") {
    const pl = state.playlists.find((p) => p.id === targetId);
    initialIds = Array.isArray(pl?.songIds) ? pl.songIds : [];
  } else if (type === "genre") {
    const gen = state.genres.find((g) => g.id === targetId);
    initialIds = Array.isArray(gen?.songIds) ? gen.songIds : [];
  }

  state.assignContext = {
    type,
    targetId,
    targetLabel,
    initialIds: new Set(initialIds),
    checkedIds: new Set(initialIds)
  };

  document.getElementById("assignModalTitle").textContent = `Assign / Unassign Songs -> ${type.toUpperCase()}: ${targetLabel}`;
  document.getElementById("assignSearchInput").value = "";
  setStatus("assignModalStatus", "");
  renderAssignModalList();
  document.getElementById("assignModalBackdrop").classList.add("open");
}

window.closeAssignModal = () => {
  state.assignContext = null;
  document.getElementById("assignModalBackdrop").classList.remove("open");
};

function getFilteredSongsForModal() {
  const q = document.getElementById("assignSearchInput").value.trim().toLowerCase();
  if (!q) return state.songs;
  return state.songs.filter((s) =>
    (s.title || "").toLowerCase().includes(q) ||
    (s.artist || "").toLowerCase().includes(q) ||
    (s.album || "").toLowerCase().includes(q)
  );
}

window.renderAssignModalList = () => {
  if (!state.assignContext) return;
  const listEl = document.getElementById("assignModalList");
  listEl.innerHTML = "";
  const songs = getFilteredSongsForModal();
  if (songs.length === 0) {
    const empty = document.createElement("div");
    empty.className = "hint";
    empty.textContent = "No songs match.";
    listEl.appendChild(empty);
    return;
  }

  songs.forEach((s) => {
    const row = document.createElement("label");
    row.className = "modal-item";

    const left = document.createElement("div");
    const title = document.createElement("div");
    title.className = "modal-item-title";
    title.textContent = s.title || s.id;
    const sub = document.createElement("div");
    sub.className = "modal-item-sub";
    sub.textContent = `${s.artist || ""} • ${s.album || "Single"} (${s.id})`;
    left.appendChild(title);
    left.appendChild(sub);

    const cb = document.createElement("input");
    cb.type = "checkbox";
    cb.checked = state.assignContext.checkedIds.has(s.id);
    cb.onchange = () => {
      if (cb.checked) state.assignContext.checkedIds.add(s.id);
      else state.assignContext.checkedIds.delete(s.id);
    };

    row.appendChild(left);
    row.appendChild(cb);
    listEl.appendChild(row);
  });
};

window.toggleFilteredAssign = (checked) => {
  if (!state.assignContext) return;
  getFilteredSongsForModal().forEach((s) => {
    if (checked) state.assignContext.checkedIds.add(s.id);
    else state.assignContext.checkedIds.delete(s.id);
  });
  window.renderAssignModalList();
};

window.saveAssignModal = async () => {
  if (!requireDb() || !state.assignContext) return;
  const { type, targetId, targetLabel, initialIds, checkedIds } = state.assignContext;

  try {
    if (type === "artist") {
      const ops = [];
      checkedIds.forEach((sid) => {
        if (!initialIds.has(sid)) {
          const song = state.songs.find((s) => s.id === sid) || { id: sid };
          const info = resolveSongArtistInfo(song);
          const nextIds = [...new Set([...info.artistIds, targetId])].slice(0, 20);
          const nextNames = [...new Set([...resolveArtistNames(nextIds), targetLabel])].slice(0, 20);
          ops.push((b) => b.update(doc(db, "songs", sid), {
            artistIds: nextIds,
            artists: nextNames,
            artistId: nextIds[0] || targetId,
            artist: nextNames.join(", ").slice(0, 200),
            updatedAt: serverTimestamp()
          }));
        }
      });
      initialIds.forEach((sid) => {
        if (!checkedIds.has(sid)) {
          const song = state.songs.find((s) => s.id === sid) || { id: sid };
          const info = resolveSongArtistInfo(song);
          const nextIds = info.artistIds.filter((aid) => aid !== targetId);
          const nextNames = nextIds.length ? resolveArtistNames(nextIds) : info.artists.filter((an) => an !== targetLabel);
          ops.push((b) => b.update(doc(db, "songs", sid), {
            artistIds: nextIds,
            artists: nextNames,
            artistId: nextIds[0] || "",
            artist: nextNames.join(", ").slice(0, 200),
            updatedAt: serverTimestamp()
          }));
        }
      });
      if (ops.length > 0) await commitBatches(ops);
    } else if (type === "album") {
      const ops = [];
      checkedIds.forEach((sid) => {
        if (!initialIds.has(sid)) {
          ops.push((b) => b.update(doc(db, "songs", sid), {
            albumId: targetId,
            album: targetLabel,
            updatedAt: serverTimestamp()
          }));
        }
      });
      initialIds.forEach((sid) => {
        if (!checkedIds.has(sid)) {
          ops.push((b) => b.update(doc(db, "songs", sid), {
            albumId: "",
            album: "Single",
            updatedAt: serverTimestamp()
          }));
        }
      });
      if (ops.length > 0) await commitBatches(ops);
      const assignedSongs = state.songs.filter((s) => checkedIds.has(s.id));
      await updateDoc(doc(db, "albums", targetId), {
        trackCount: assignedSongs.length,
        durationSec: assignedSongs.reduce((acc, s) => acc + (parseInt(s.durationSec, 10) || 0), 0),
        updatedAt: serverTimestamp()
      });
    } else if (type === "playlist") {
      const songIds = [...checkedIds].slice(0, 500);
      await updateDoc(doc(db, "curatedPlaylists", targetId), {
        songIds,
        updatedAt: serverTimestamp()
      });
    } else if (type === "genre") {
      const songIds = [...checkedIds].slice(0, 500);
      const ops = [
        (b) => b.update(doc(db, "genres", targetId), { songIds, updatedAt: serverTimestamp() })
      ];
      checkedIds.forEach((sid) => {
        if (!initialIds.has(sid)) {
          const song = state.songs.find((s) => s.id === sid) || { id: sid };
          const info = resolveSongGenreInfo(song);
          const nextIds = [...new Set([...info.genreIds, targetId])].slice(0, 20);
          const nextNames = [...new Set([...info.genres, targetLabel])].slice(0, 20);
          ops.push((b) => b.update(doc(db, "songs", sid), {
            genreIds: nextIds,
            genres: nextNames,
            updatedAt: serverTimestamp()
          }));
        }
      });
      initialIds.forEach((sid) => {
        if (!checkedIds.has(sid)) {
          const song = state.songs.find((s) => s.id === sid) || { id: sid };
          const info = resolveSongGenreInfo(song);
          const nextIds = info.genreIds.filter((gid) => gid !== targetId);
          const nextNames = info.genres.filter((gn) => gn !== targetLabel);
          ops.push((b) => b.update(doc(db, "songs", sid), {
            genreIds: nextIds,
            genres: nextNames,
            updatedAt: serverTimestamp()
          }));
        }
      });
      await commitBatches(ops);
    }

    window.closeAssignModal();
    await window.refreshAllData();
  } catch (e) {
    setStatus("assignModalStatus", "Save failed: " + e.message, true);
  }
};

// ==================== BATCH JSON & COPY HELPERS (ALL COLLECTIONS) ====================
const BATCH_ENTITY_CONFIG = {
  songs: { textareaId: "batchSongsJson", statusId: "batchSongStatus" },
  artists: { textareaId: "batchArtistsJson", statusId: "batchArtistsStatus" },
  genres: { textareaId: "batchGenresJson", statusId: "batchGenresStatus" },
  albums: { textareaId: "batchAlbumsJson", statusId: "batchAlbumsStatus" },
  playlists: { textareaId: "batchPlaylistsJson", statusId: "batchPlaylistsStatus" },
  users: { textareaId: "batchUsersJson", statusId: "batchUsersStatus" }
};

function serializeForExport(type) {
  if (type === "songs") {
    return state.songs.map((s) => {
      const artistInfo = resolveSongArtistInfo(s);
      const genreInfo = resolveSongGenreInfo(s);
      return {
        id: s.id,
        title: s.title || "",
        artist: artistInfo.artists.join(", ") || s.artist || "",
        artistId: artistInfo.artistIds[0] || s.artistId || "",
        artistIds: artistInfo.artistIds,
        artists: artistInfo.artists,
        album: s.album || "Single",
        albumId: s.albumId || "",
        durationSec: s.durationSec ?? 0,
        audioUrl: s.audioUrl || "",
        coverUrl: s.coverUrl || "",
        isLossless: Boolean(s.isLossless),
        bitrateKbps: s.bitrateKbps ?? 320,
        lyrics: s.lyrics ?? null,
        genreIds: genreInfo.genreIds,
        genres: genreInfo.genres,
        releaseDate: s.releaseDate && typeof s.releaseDate.toDate === "function"
          ? s.releaseDate.toDate().toISOString()
          : null
      };
    });
  }
  if (type === "artists") {
    return state.artists.map((a) => ({
      id: a.id,
      name: a.name || "",
      bio: a.bio || "",
      imageUrl: a.imageUrl || "",
      monthlyListeners: a.monthlyListeners || "0",
      isVerified: Boolean(a.isVerified)
    }));
  }
  if (type === "genres") {
    return state.genres.map((g) => ({
      id: g.id,
      name: g.name || "",
      description: g.description || "",
      coverUrl: g.coverUrl || "",
      songIds: Array.isArray(g.songIds) ? g.songIds : []
    }));
  }
  if (type === "albums") {
    return state.albums.map((a) => ({
      id: a.id,
      title: a.title || "",
      artist: a.artist || "",
      artistId: a.artistId || "",
      coverUrl: a.coverUrl || "",
      releaseYear: a.releaseYear ?? 2026,
      trackCount: a.trackCount ?? 0,
      durationSec: a.durationSec ?? 0,
      recordLabel: a.recordLabel || ""
    }));
  }
  if (type === "playlists") {
    return state.playlists.map((p) => ({
      id: p.id,
      name: p.name || "",
      description: p.description || "",
      coverUrl: p.coverUrl || "",
      creatorName: p.creatorName || "Melodia Studio",
      isPublic: p.isPublic !== false,
      isCollaborative: Boolean(p.isCollaborative),
      isAutoSync: p.isAutoSync !== false,
      songIds: Array.isArray(p.songIds) ? p.songIds : []
    }));
  }
  if (type === "users") {
    return state.users.map((u) => ({
      id: u.id,
      displayName: u.displayName || "",
      email: u.email || "",
      role: u.role || "user",
      status: u.status || "active",
      artistId: u.artistId || null,
      artistRequestStatus: u.artistRequestStatus || "none",
      requestedArtistName: u.requestedArtistName || null,
      preferredGenres: Array.isArray(u.preferredGenres) ? u.preferredGenres : []
    }));
  }
  return [];
}

window.copyCollectionJson = async (type) => {
  const cfg = BATCH_ENTITY_CONFIG[type];
  if (!cfg) return;
  const jsonText = JSON.stringify(serializeForExport(type), null, 2);
  const textarea = document.getElementById(cfg.textareaId);
  textarea.value = jsonText;
  textarea.focus();
  textarea.select();

  try {
    if (navigator.clipboard && navigator.clipboard.writeText) {
      await navigator.clipboard.writeText(jsonText);
      setStatus(cfg.statusId, `Copied ${type} JSON (${serializeForExport(type).length} items) to clipboard.`);
      return;
    }
  } catch (_) {
    // Fallback already populated and selected textarea
  }
  setStatus(cfg.statusId, `Loaded ${type} JSON into box — press Ctrl+C to copy.`);
};

window.fillSampleBatchEntity = (type) => {
  const cfg = BATCH_ENTITY_CONFIG[type];
  if (!cfg) return;
  const samples = {
    artists: [
      {
        name: "Aurora Waves",
        bio: "Synthwave & dream-pop project.",
        imageUrl: "https://res.cloudinary.com/demo/image/upload/aurora.jpg",
        monthlyListeners: "1.2M",
        isVerified: true
      },
      {
        name: "Neon Pulse",
        bio: "Electronic producer.",
        imageUrl: "",
        monthlyListeners: "450K",
        isVerified: false
      }
    ],
    genres: [
      {
        name: "Synthwave",
        description: "Retro 80s analog synthesizer music",
        coverUrl: "",
        songIds: []
      },
      {
        name: "Lo-Fi Chill",
        description: "Relaxing beats for focus and study",
        coverUrl: "",
        songIds: []
      }
    ],
    albums: [
      {
        title: "Neon Odyssey",
        artist: "Aurora Waves",
        releaseYear: 2026,
        recordLabel: "Melodia Records",
        coverUrl: ""
      }
    ],
    playlists: [
      {
        name: "Late Night Drive",
        creatorName: "Melodia Studio",
        description: "Best midnight synth tracks",
        coverUrl: "",
        isPublic: true,
        isCollaborative: false,
        isAutoSync: true,
        songIds: []
      }
    ],
    users: [
      {
        email: "listener1@melodia.app",
        password: "Password123",
        displayName: "Listener One",
        role: "user",
        status: "active",
        preferredGenres: ["Synthwave", "Pop"]
      },
      {
        email: "artist1@melodia.app",
        password: "Password123",
        displayName: "Artist One",
        role: "artist",
        status: "active",
        requestedArtistName: "Artist One",
        preferredGenres: ["Synthwave"]
      }
    ]
  };
  document.getElementById(cfg.textareaId).value = JSON.stringify(samples[type] || [], null, 2);
};

window.batchCreateEntities = async (type) => {
  if (!requireDb()) return;
  const cfg = BATCH_ENTITY_CONFIG[type];
  if (!cfg) return;
  try {
    const raw = document.getElementById(cfg.textareaId).value.trim();
    const items = JSON.parse(raw);
    if (!Array.isArray(items) || items.length === 0) {
      throw new Error("JSON must be a non-empty array.");
    }

    const ops = [];
    const songById = new Map(state.songs.map((s) => [s.id, s]));

    items.forEach((item, idx) => {
      if (type === "artists") {
        const name = String(item.name || "").trim();
        const imageUrl = String(item.imageUrl || "").trim();
        if (!name || name.length > 200) throw new Error(`Item #${idx + 1}: name must be 1..200 chars.`);
        if (imageUrl && !/^https?:\/\//.test(imageUrl)) throw new Error(`Item #${idx + 1}: invalid imageUrl.`);
        const id = (item.id && String(item.id).trim()) || `${makeId("art")}_${idx}`;
        const listenersLabel = String(item.monthlyListeners ?? "0").slice(0, 50);
        ops.push((b) => b.set(doc(db, "artists", id), {
          name,
          bio: String(item.bio || "").slice(0, 5000),
          imageUrl,
          monthlyListeners: listenersLabel,
          monthlyListenersCount: parseMonthlyListenersCount(listenersLabel),
          monthlyListenersMonth: getCurrentUtcYearMonth(),
          isVerified: item.isVerified !== false,
          createdAt: serverTimestamp(),
          updatedAt: serverTimestamp()
        }));
      } else if (type === "genres") {
        const name = String(item.name || "").trim();
        const coverUrl = String(item.coverUrl || "").trim();
        const songIds = Array.isArray(item.songIds) ? [...new Set(item.songIds.map(String))].slice(0, 500) : [];
        if (!name || name.length > 100) throw new Error(`Item #${idx + 1}: name must be 1..100 chars.`);
        if (coverUrl && !/^https?:\/\//.test(coverUrl)) throw new Error(`Item #${idx + 1}: invalid coverUrl.`);
        const id = (item.id && String(item.id).trim()) || `${makeId("gen")}_${idx}`;
        ops.push((b) => b.set(doc(db, "genres", id), {
          name,
          description: String(item.description || "").slice(0, 1000),
          coverUrl,
          songIds,
          createdAt: serverTimestamp(),
          updatedAt: serverTimestamp()
        }));
        songIds.forEach((sid) => {
          const existingSong = songById.get(sid);
          if (existingSong) {
            const info = resolveSongGenreInfo(existingSong);
            ops.push((b) => b.update(doc(db, "songs", sid), {
              genreIds: [...new Set([...info.genreIds, id])].slice(0, 20),
              genres: [...new Set([...info.genres, name])].slice(0, 20),
              updatedAt: serverTimestamp()
            }));
          }
        });
      } else if (type === "albums") {
        const title = String(item.title || "").trim();
        const artist = String(item.artist || "").trim();
        const coverUrl = String(item.coverUrl || "").trim();
        const releaseYear = parseInt(item.releaseYear ?? 2026, 10);
        const trackCount = parseInt(item.trackCount ?? 0, 10) || 0;
        const durationSec = parseInt(item.durationSec ?? 0, 10) || 0;
        if (!title || title.length > 200 || !artist || artist.length > 200) {
          throw new Error(`Item #${idx + 1}: title and artist are required (1..200 chars).`);
        }
        if (Number.isNaN(releaseYear) || releaseYear < 1900 || releaseYear > 2100) {
          throw new Error(`Item #${idx + 1}: releaseYear must be 1900..2100.`);
        }
        if (coverUrl && !/^https?:\/\//.test(coverUrl)) throw new Error(`Item #${idx + 1}: invalid coverUrl.`);
        const matchedArtist = state.artists.find((a) => a.name.toLowerCase() === artist.toLowerCase());
        const artistId = String(item.artistId || matchedArtist?.id || slug(artist, "art")).slice(0, 100);
        const id = (item.id && String(item.id).trim()) || `${makeId("alb")}_${idx}`;
        ops.push((b) => b.set(doc(db, "albums", id), {
          title,
          artist,
          artistId,
          coverUrl,
          releaseYear,
          trackCount: Math.max(0, Math.min(1000, trackCount)),
          durationSec: Math.max(0, Math.min(604800, durationSec)),
          recordLabel: String(item.recordLabel || "Melodia Records").slice(0, 200),
          createdAt: serverTimestamp(),
          updatedAt: serverTimestamp()
        }));
      } else if (type === "playlists") {
        const name = String(item.name || "").trim();
        const creatorName = String(item.creatorName || "Melodia Studio").trim();
        const coverUrl = String(item.coverUrl || "").trim();
        const songIds = Array.isArray(item.songIds) ? [...new Set(item.songIds.map(String))].slice(0, 500) : [];
        if (!name || name.length > 100 || !creatorName || creatorName.length > 100) {
          throw new Error(`Item #${idx + 1}: name and creatorName are required (1..100 chars).`);
        }
        if (coverUrl && !/^https?:\/\//.test(coverUrl)) throw new Error(`Item #${idx + 1}: invalid coverUrl.`);
        const id = (item.id && String(item.id).trim()) || `${makeId("pl")}_${idx}`;
        ops.push((b) => b.set(doc(db, "curatedPlaylists", id), {
          name,
          description: String(item.description || "").slice(0, 1000),
          coverUrl,
          creatorName,
          isPublic: item.isPublic !== false,
          isCollaborative: Boolean(item.isCollaborative),
          isAutoSync: item.isAutoSync !== false,
          songIds,
          createdAt: serverTimestamp(),
          updatedAt: serverTimestamp()
        }));
      }
    });

    await commitBatches(ops);
    setStatus(cfg.statusId, `Created ${items.length} ${type} item(s) successfully.`);
    document.getElementById(cfg.textareaId).value = "";
    await window.refreshAllData();
  } catch (e) {
    setStatus(cfg.statusId, "Batch create failed: " + e.message, true);
  }
};

// ==================== UNIFIED SEARCHABLE PICKER MODAL ====================
window.openSearchPicker = (mode, extra = null) => {
  let title = "Select Item";
  let multi = false;
  let items = [];
  let initialSelected = [];

  if (mode === "songArtists" || mode === "batchEditArtists") {
    title = "Search & Select Artists";
    multi = true;
    items = state.artists.map((a) => ({
      id: a.id,
      title: a.name || a.id,
      sub: `${a.monthlyListeners || "0"} listeners${a.isVerified ? " • Verified" : ""}`
    }));
    initialSelected = mode === "songArtists" ? state.songArtistIds : state.batchEditArtistIds;
  } else if (mode === "albumArtist" || mode === "userArtist" || mode === "userFormArtist") {
    title = (mode === "userArtist" || mode === "userFormArtist") ? "Link Artist Profile to User" : "Search & Select Artist";
    items = state.artists.map((a) => ({
      id: a.id,
      title: a.name || a.id,
      sub: `${a.monthlyListeners || "0"} listeners • ${a.id}`
    }));
  } else if (mode === "songAlbum") {
    title = "Search & Select Album";
    items = state.albums.map((a) => ({
      id: a.id,
      title: a.title || a.id,
      sub: `${a.artist || ""} (${a.releaseYear || ""}) • ${a.id}`
    }));
  } else if (mode === "songGenres" || mode === "batchEditGenres") {
    title = "Search & Select Genres";
    multi = true;
    items = state.genres.map((g) => ({
      id: g.id,
      title: g.name || g.id,
      sub: `${g.description || "Genre"} • ${g.id}`
    }));
    initialSelected = mode === "songGenres" ? state.songGenreIds : state.batchEditGenreIds;
  } else if (mode === "songPlaylists") {
    title = "Search & Select Curated Playlists";
    multi = true;
    items = state.playlists.map((p) => ({
      id: p.id,
      title: p.name || p.id,
      sub: `${p.creatorName || ""} • ${(p.songIds || []).length} tracks • ${p.id}`
    }));
    initialSelected = state.songPlaylistIds;
  }

  state.pickerContext = {
    mode,
    multi,
    items,
    selectedIds: new Set(initialSelected),
    extra
  };
  document.getElementById("pickerModalTitle").textContent = title;
  document.getElementById("pickerModalHint").textContent = multi
    ? "Type keywords to filter, check items, then click Apply Selection."
    : "Type keywords to filter, then click an item to select.";
  document.getElementById("pickerSearchInput").value = "";
  document.getElementById("pickerMultiActions").style.display = multi ? "flex" : "none";
  document.getElementById("pickerApplyBtn").style.display = multi ? "inline-block" : "none";
  renderSearchPickerList();
  document.getElementById("pickerModalBackdrop").classList.add("open");
  document.getElementById("pickerSearchInput").focus();
};

window.closeSearchPicker = () => {
  state.pickerContext = null;
  document.getElementById("pickerModalBackdrop").classList.remove("open");
};

function getFilteredPickerItems() {
  if (!state.pickerContext) return [];
  const q = document.getElementById("pickerSearchInput").value.trim().toLowerCase();
  if (!q) return state.pickerContext.items;
  return state.pickerContext.items.filter((it) =>
    it.title.toLowerCase().includes(q) ||
    it.sub.toLowerCase().includes(q) ||
    it.id.toLowerCase().includes(q)
  );
}

window.renderSearchPickerList = () => {
  if (!state.pickerContext) return;
  const listEl = document.getElementById("pickerModalList");
  listEl.innerHTML = "";
  const filtered = getFilteredPickerItems();
  if (filtered.length === 0) {
    const empty = document.createElement("div");
    empty.className = "hint";
    empty.textContent = "No matching items found.";
    listEl.appendChild(empty);
    return;
  }

  const { multi, selectedIds } = state.pickerContext;
  filtered.forEach((it) => {
    const row = document.createElement(multi ? "label" : "div");
    row.className = "modal-item";
    const left = document.createElement("div");
    const t = document.createElement("div");
    t.className = "modal-item-title";
    t.textContent = it.title;
    const s = document.createElement("div");
    s.className = "modal-item-sub";
    s.textContent = it.sub;
    left.appendChild(t);
    left.appendChild(s);
    row.appendChild(left);

    if (multi) {
      const cb = document.createElement("input");
      cb.type = "checkbox";
      cb.checked = selectedIds.has(it.id);
      cb.onchange = () => {
        if (cb.checked) selectedIds.add(it.id);
        else selectedIds.delete(it.id);
      };
      row.appendChild(cb);
    } else {
      const pickBtn = makeBtn("Select", "secondary sm", () => selectSinglePickerItem(it.id));
      row.onclick = () => selectSinglePickerItem(it.id);
      row.appendChild(pickBtn);
    }
    listEl.appendChild(row);
  });
};

window.toggleSearchPickerFiltered = (checked) => {
  if (!state.pickerContext || !state.pickerContext.multi) return;
  getFilteredPickerItems().forEach((it) => {
    if (checked) state.pickerContext.selectedIds.add(it.id);
    else state.pickerContext.selectedIds.delete(it.id);
  });
  renderSearchPickerList();
};

async function selectSinglePickerItem(itemId) {
  if (!state.pickerContext) return;
  const { mode, extra } = state.pickerContext;
  if (mode === "songAlbum") {
    const album = state.albums.find((a) => a.id === itemId);
    if (album) {
      document.getElementById("songAlbum").value = album.title;
      document.getElementById("songAlbumId").value = album.id;
      renderSongPickersUI();
    }
  } else if (mode === "albumArtist") {
    const artist = state.artists.find((a) => a.id === itemId);
    if (artist) {
      document.getElementById("albumArtist").value = artist.name;
      document.getElementById("albumArtistId").value = artist.id;
      updateAlbumArtistBadge();
    }
  } else if (mode === "userFormArtist") {
    state.userFormArtistId = itemId;
    updateUserFormArtistBadge();
  } else if (mode === "userArtist" && extra?.uid) {
    try {
      await updateDoc(doc(db, "users", extra.uid), {
        role: "artist",
        artistId: itemId,
        artistRequestStatus: "approved",
        updatedAt: serverTimestamp()
      });
      setStatus("usersStatus", `Linked user ${extra.uid} to artist ${itemId} and granted artist role.`);
      window.closeSearchPicker();
      await window.refreshAllData();
      return;
    } catch (e) {
      setStatus("usersStatus", "Link artist failed: " + e.message, true);
    }
  }
  window.closeSearchPicker();
}

window.applySearchPicker = () => {
  if (!state.pickerContext) return;
  const { mode, selectedIds } = state.pickerContext;
  if (mode === "songArtists") {
    state.songArtistIds = [...selectedIds].slice(0, 20);
    renderSongPickersUI();
  } else if (mode === "batchEditArtists") {
    state.batchEditArtistIds = [...selectedIds].slice(0, 20);
    document.getElementById("batchEditUpdateArtists").checked = true;
    renderBatchEditArtistsUI();
  } else if (mode === "songGenres") {
    state.songGenreIds = [...selectedIds].slice(0, 20);
    renderSongPickersUI();
  } else if (mode === "songPlaylists") {
    state.songPlaylistIds = [...selectedIds].slice(0, 50);
    renderSongPickersUI();
  } else if (mode === "batchEditGenres") {
    state.batchEditGenreIds = [...selectedIds].slice(0, 20);
    document.getElementById("batchEditUpdateGenres").checked = true;
    renderBatchEditGenresUI();
  }
  window.closeSearchPicker();
};

// ==================== USERS & ARTIST APPROVALS ====================
function updateUserFormArtistBadge() {
  const id = state.userFormArtistId;
  const obj = state.artists.find((a) => a.id === id);
  document.getElementById("userFormArtistBadge").textContent = obj
    ? `${obj.name} (${obj.id})`
    : (id ? id : "None");
}

window.clearUserFormArtist = () => {
  state.userFormArtistId = "";
  updateUserFormArtistBadge();
};

window.saveUser = async () => {
  if (!requireDb()) return;
  const isEdit = Boolean(state.editing.userId);
  const displayName = document.getElementById("userDisplayName").value.trim();
  const email = document.getElementById("userEmail").value.trim();
  const password = document.getElementById("userPassword").value;
  const manualUid = document.getElementById("userUidInput").value.trim();
  const role = document.getElementById("userRole").value;
  const status = document.getElementById("userStatus").value;
  const artistRequestStatus = document.getElementById("userArtistRequestStatus").value;
  const requestedArtistName = document.getElementById("userRequestedArtistName").value.trim() || null;
  const preferredGenres = document.getElementById("userPreferredGenres").value
    .split(",")
    .map((s) => s.trim())
    .filter(Boolean)
    .slice(0, 30);

  if (!displayName || displayName.length > 100) {
    return setStatus("userFormStatus", "Display Name must be 1..100 chars.", true);
  }
  if (!isEdit && !/^[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\.[a-zA-Z]{2,}$/.test(email)) {
    return setStatus("userFormStatus", "Valid Email is required.", true);
  }

  try {
    let linkedArtistId = state.userFormArtistId || null;
    if (role === "artist" && !linkedArtistId) {
      const artistName = requestedArtistName || displayName;
      const existingArtist = state.artists.find((a) => (a.name || "").toLowerCase() === artistName.toLowerCase());
      if (existingArtist) {
        linkedArtistId = existingArtist.id;
      } else {
        linkedArtistId = makeId("art");
        await setDoc(doc(db, "artists", linkedArtistId), {
          name: artistName.slice(0, 200),
          bio: "",
          imageUrl: "",
          monthlyListeners: "0",
          isVerified: true,
          createdAt: serverTimestamp(),
          updatedAt: serverTimestamp()
        });
      }
    }

    const effectiveReqStatus = role === "artist" && artistRequestStatus === "none" ? "approved" : artistRequestStatus;

    if (isEdit) {
      await updateDoc(doc(db, "users", state.editing.userId), {
        displayName,
        role,
        status,
        artistId: linkedArtistId,
        artistRequestStatus: effectiveReqStatus,
        requestedArtistName,
        preferredGenres,
        updatedAt: serverTimestamp()
      });
      setStatus("userFormStatus", "Updated user " + state.editing.userId);
    } else {
      let uid = manualUid;
      if (!uid) {
        if (!password || password.length < 6) {
          return setStatus("userFormStatus", "Provide Password (>= 6 chars) to create Auth user, or paste an Existing Auth UID.", true);
        }
        uid = await createAuthAccountWithoutSigningOutAdmin(email, password, displayName);
      }
      await setDoc(doc(db, "users", uid), {
        email,
        displayName,
        role,
        status,
        preferredGenres,
        avatarUrl: "",
        artistId: linkedArtistId,
        artistRequestStatus: effectiveReqStatus,
        requestedArtistName,
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp()
      });
      setStatus("userFormStatus", "Created user " + uid);
    }
    window.resetUserForm();
    await window.refreshAllData();
  } catch (e) {
    setStatus("userFormStatus", "User save failed: " + e.message, true);
  }
};

window.editUser = (uid) => {
  const u = state.users.find((x) => x.id === uid);
  if (!u) return;
  state.editing.userId = u.id;
  document.getElementById("userFormTitle").textContent = "Edit User: " + u.id;
  document.getElementById("userSubmitBtn").textContent = "Update User";
  document.getElementById("userCancelBtn").style.display = "inline-block";

  document.getElementById("userDisplayName").value = u.displayName || "";
  document.getElementById("userEmail").value = u.email || "";
  document.getElementById("userEmail").disabled = true;
  document.getElementById("userPassword").value = "";
  document.getElementById("userPassword").disabled = true;
  document.getElementById("userUidInput").value = u.id;
  document.getElementById("userUidInput").disabled = true;
  document.getElementById("userRole").value = u.role || "user";
  document.getElementById("userStatus").value = u.status || "active";
  document.getElementById("userArtistRequestStatus").value = u.artistRequestStatus || "none";
  document.getElementById("userRequestedArtistName").value = u.requestedArtistName || "";
  document.getElementById("userPreferredGenres").value = Array.isArray(u.preferredGenres) ? u.preferredGenres.join(", ") : "";
  state.userFormArtistId = u.artistId || "";
  updateUserFormArtistBadge();
  window.switchTab("users");
  window.scrollTo({ top: 0, behavior: "smooth" });
};

window.resetUserForm = () => {
  state.editing.userId = null;
  document.getElementById("userFormTitle").textContent = "Create User";
  document.getElementById("userSubmitBtn").textContent = "Create User";
  document.getElementById("userCancelBtn").style.display = "none";
  ["userDisplayName", "userEmail", "userPassword", "userUidInput", "userRequestedArtistName", "userPreferredGenres"].forEach((id) => {
    const el = document.getElementById(id);
    el.value = "";
    el.disabled = false;
  });
  document.getElementById("userRole").value = "user";
  document.getElementById("userStatus").value = "active";
  document.getElementById("userArtistRequestStatus").value = "none";
  state.userFormArtistId = "";
  updateUserFormArtistBadge();
};

window.deleteUserDoc = async (uid) => {
  if (!requireDb()) return;
  if (!confirm(`Delete Firestore profile for user ${uid}? (Auth account in Authentication tab must be deleted separately in Firebase Console if needed.)`)) return;
  try {
    await deleteDoc(doc(db, "users", uid));
    setStatus("usersStatus", "Deleted Firestore user doc " + uid);
    await window.refreshAllData();
  } catch (e) {
    setStatus("usersStatus", "Delete failed: " + e.message, true);
  }
};

window.batchCreateUsers = async () => {
  if (!requireDb()) return;
  try {
    const raw = document.getElementById("batchUsersJson").value.trim();
    const items = JSON.parse(raw);
    if (!Array.isArray(items) || items.length === 0) {
      throw new Error("JSON must be a non-empty array.");
    }

    const ops = [];
    for (let idx = 0; idx < items.length; idx++) {
      const item = items[idx];
      const email = String(item.email || "").trim();
      const displayName = String(item.displayName || "").trim();
      const role = ["user", "artist", "admin"].includes(item.role) ? item.role : "user";
      const status = ["active", "suspended", "deactivated"].includes(item.status) ? item.status : "active";
      const preferredGenres = Array.isArray(item.preferredGenres) ? item.preferredGenres.map(String).slice(0, 30) : [];
      if (!/^[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\.[a-zA-Z]{2,}$/.test(email) || !displayName) {
        throw new Error(`Item #${idx + 1}: valid email and displayName are required.`);
      }

      let uid = String(item.uid || item.id || "").trim();
      if (!uid) {
        const pw = String(item.password || "");
        if (pw.length < 6) {
          throw new Error(`Item #${idx + 1}: provide password (>= 6 chars) or existing uid/id.`);
        }
        uid = await createAuthAccountWithoutSigningOutAdmin(email, pw, displayName);
      }

      let artistId = item.artistId ? String(item.artistId).trim() : null;
      const requestedArtistName = item.requestedArtistName ? String(item.requestedArtistName).trim() : null;
      if (role === "artist" && !artistId) {
        const artName = requestedArtistName || displayName;
        const existing = state.artists.find((a) => (a.name || "").toLowerCase() === artName.toLowerCase());
        if (existing) {
          artistId = existing.id;
        } else {
          artistId = `${makeId("art")}_${idx}`;
          ops.push((b) => b.set(doc(db, "artists", artistId), {
            name: artName.slice(0, 200),
            bio: "",
            imageUrl: "",
            monthlyListeners: "0",
            isVerified: true,
            createdAt: serverTimestamp(),
            updatedAt: serverTimestamp()
          }));
        }
      }

      const artistRequestStatus = ["none", "pending", "approved", "rejected"].includes(item.artistRequestStatus)
        ? item.artistRequestStatus
        : (role === "artist" ? "approved" : "none");

      ops.push((b) => b.set(doc(db, "users", uid), {
        email,
        displayName,
        role,
        status,
        preferredGenres,
        avatarUrl: item.avatarUrl ? String(item.avatarUrl) : "",
        artistId,
        artistRequestStatus,
        requestedArtistName,
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp()
      }));
    }

    await commitBatches(ops);
    setStatus("batchUsersStatus", `Created ${items.length} user(s) successfully.`);
    document.getElementById("batchUsersJson").value = "";
    await window.refreshAllData();
  } catch (e) {
    setStatus("batchUsersStatus", "Batch create failed: " + e.message, true);
  }
};

window.renderUsersTable = () => {
  const q = (document.getElementById("usersSearchInput")?.value || "").trim().toLowerCase();
  const filter = document.getElementById("usersRoleFilter")?.value || "";
  const filtered = state.users.filter((u) => {
    if (filter === "pending" && u.artistRequestStatus !== "pending") return false;
    if (filter && filter !== "pending" && (u.role || "user") !== filter) return false;
    if (!q) return true;
    return (u.displayName || "").toLowerCase().includes(q) ||
      (u.email || "").toLowerCase().includes(q) ||
      (u.requestedArtistName || "").toLowerCase().includes(q) ||
      (u.artistId || "").toLowerCase().includes(q);
  });

  document.getElementById("usersCount").textContent = `${filtered.length}/${state.users.length}`;
  const tbody = document.getElementById("usersBody");
  tbody.innerHTML = "";
  filtered.forEach((u) => {
    const tr = document.createElement("tr");
    const artistObj = state.artists.find((a) => a.id === u.artistId);
    const linkedLabel = u.artistId
      ? (artistObj ? `${artistObj.name} (${u.artistId})` : u.artistId)
      : "—";

    const reqTd = document.createElement("td");
    const reqStatus = u.artistRequestStatus || "none";
    if (reqStatus !== "none") {
      const pill = document.createElement("span");
      pill.className = "pill";
      if (reqStatus === "pending") {
        pill.style.borderColor = "var(--warning)";
        pill.style.color = "var(--warning)";
      } else if (reqStatus === "approved") {
        pill.style.borderColor = "var(--secondary)";
        pill.style.color = "var(--secondary)";
      } else if (reqStatus === "rejected") {
        pill.style.borderColor = "var(--danger)";
        pill.style.color = "#ff6b8b";
      }
      pill.textContent = `${reqStatus.toUpperCase()}${u.requestedArtistName ? `: ${u.requestedArtistName}` : ""}`;
      reqTd.appendChild(pill);
    } else {
      reqTd.textContent = "—";
    }

    tr.appendChild(makeCell(u.id));
    tr.appendChild(makeCell(u.displayName || ""));
    tr.appendChild(makeCell(u.email || ""));
    tr.appendChild(makeCell(u.role || "user"));
    tr.appendChild(makeCell(linkedLabel));
    tr.appendChild(reqTd);
    tr.appendChild(makeCell(u.status || "active"));

    const act = document.createElement("td");
    act.className = "actions-cell";
    act.appendChild(makeBtn("Edit", "ghost sm", () => window.editUser(u.id)));
    if (u.artistRequestStatus === "pending" || u.role === "user") {
      act.appendChild(makeBtn("Approve Artist", "secondary sm", () => window.approveArtistUser(u.id)));
    }
    if (u.artistRequestStatus === "pending") {
      act.appendChild(makeBtn("Reject", "danger sm", () => window.rejectArtistUser(u.id)));
    }
    act.appendChild(makeBtn("Link Artist", "ghost sm", () => window.openSearchPicker("userArtist", { uid: u.id })));
    if (u.role === "artist") {
      act.appendChild(makeBtn("Demote", "warning sm", () => window.setUserRole(u.id, "user")));
    }
    const nextStatus = (u.status || "active") === "active" ? "suspended" : "active";
    act.appendChild(makeBtn(nextStatus === "suspended" ? "Suspend" : "Activate", "ghost sm", () => window.setUserStatus(u.id, nextStatus)));
    act.appendChild(makeBtn("Delete", "danger sm", () => window.deleteUserDoc(u.id)));
    tr.appendChild(act);
    tbody.appendChild(tr);
  });
};

window.approveArtistUser = async (uid) => {
  if (!requireDb()) return;
  const u = state.users.find((x) => x.id === uid);
  if (!u) return;
  try {
    const stageName = (u.requestedArtistName || u.displayName || u.email.split("@")[0] || "Artist").trim();
    let targetArtist = state.artists.find((a) => a.id === u.artistId) ||
      state.artists.find((a) => (a.name || "").toLowerCase() === stageName.toLowerCase());
    const ops = [];
    let artistId = targetArtist?.id;
    if (!artistId) {
      artistId = makeId("art");
      ops.push((b) => b.set(doc(db, "artists", artistId), {
        name: stageName.slice(0, 200),
        bio: "",
        imageUrl: "",
        monthlyListeners: "0",
        isVerified: true,
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp()
      }));
    }
    ops.push((b) => b.update(doc(db, "users", uid), {
      role: "artist",
      artistId,
      artistRequestStatus: "approved",
      updatedAt: serverTimestamp()
    }));
    await commitBatches(ops);
    setStatus("usersStatus", `Approved ${stageName} (${uid}) as Artist (${artistId}).`);
    await window.refreshAllData();
  } catch (e) {
    setStatus("usersStatus", "Approve failed: " + e.message, true);
  }
};

window.rejectArtistUser = async (uid) => {
  if (!requireDb()) return;
  try {
    await updateDoc(doc(db, "users", uid), {
      artistRequestStatus: "rejected",
      updatedAt: serverTimestamp()
    });
    setStatus("usersStatus", `Rejected artist request for ${uid}.`);
    await window.refreshAllData();
  } catch (e) {
    setStatus("usersStatus", "Reject failed: " + e.message, true);
  }
};

window.setUserRole = async (uid, role) => {
  if (!requireDb()) return;
  try {
    const patch = { role, updatedAt: serverTimestamp() };
    if (role === "user") patch.artistRequestStatus = "none";
    await updateDoc(doc(db, "users", uid), patch);
    setStatus("usersStatus", `Updated role for ${uid} -> ${role}.`);
    await window.refreshAllData();
  } catch (e) {
    setStatus("usersStatus", "Role update failed: " + e.message, true);
  }
};

window.setUserStatus = async (uid, status) => {
  if (!requireDb()) return;
  try {
    await updateDoc(doc(db, "users", uid), { status, updatedAt: serverTimestamp() });
    setStatus("usersStatus", `Updated status for ${uid} -> ${status}.`);
    await window.refreshAllData();
  } catch (e) {
    setStatus("usersStatus", "Status update failed: " + e.message, true);
  }
};

renderSongPickersUI();
