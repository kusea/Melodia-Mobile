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
  songCredits: [],
  batchEditArtistIds: [],
  batchEditGenreIds: [],
  userFormArtistId: "",
  editing: { songId: null, artistId: null, genreId: null, albumId: null, playlistId: null, userId: null },
  pickerContext: null, // { mode, multi, items, selectedIds: Set, extra }
  assignContext: null, // { type: 'artist'|'genre'|'album'|'playlist', targetId, targetLabel, checkedIds: Set }
  jsonPatchContext: null, // { type, docId }
  exportJsonContext: null, // { type }
  player: {
    mode: null, // 'catalog' | 'form' | null
    songId: null,
    title: "",
    artist: "",
    coverUrl: "",
    audioUrl: "",
    lyrics: "",
    parsedLyrics: { lines: [], isSynced: false },
    activeLineIndex: -1,
    drawerOpen: true,
    detectedDurationSec: 0
  }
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

  renderSongCreditsUI();
}

function normalizeSongCredits(rawCredits, artistById, artistByName, labelPrefix = "Credits") {
  if (rawCredits === undefined || rawCredits === null) return [];

  let entries = [];
  if (Array.isArray(rawCredits)) {
    entries = rawCredits;
  } else if (typeof rawCredits === "object") {
    const roleGroupMap = [
      ["composers", "Composer"],
      ["writers", "Written by"],
      ["lyricists", "Lyricist"],
      ["producers", "Producer"],
      ["arrangers", "Arranger"]
    ];
    roleGroupMap.forEach(([key, defaultRole]) => {
      if (Array.isArray(rawCredits[key])) {
        rawCredits[key].forEach((entry) => {
          if (typeof entry === "string") {
            entries.push({ name: entry, role: defaultRole });
          } else if (entry && typeof entry === "object") {
            entries.push({ ...entry, role: entry.role || defaultRole });
          }
        });
      }
    });
  } else {
    throw new Error(`${labelPrefix} must be an array of { name, role } objects.`);
  }

  const normalized = [];
  const seen = new Set();
  for (let i = 0; i < entries.length; i++) {
    const entry = entries[i];
    if (!entry || typeof entry !== "object") {
      throw new Error(`${labelPrefix} item #${i + 1} must be an object with name and role.`);
    }
    const name = String(entry.name || "").trim();
    const role = String(entry.role || "").trim() || "Contributor";
    if (!name || name.length > 200) {
      throw new Error(`${labelPrefix} item #${i + 1} requires name (1..200 chars).`);
    }
    if (role.length > 100) {
      throw new Error(`${labelPrefix} item #${i + 1} role must be <= 100 chars.`);
    }

    const rawArtistId = entry.artistId ? String(entry.artistId).trim() : "";
    const resolvedArtistId = (rawArtistId && artistById.has(rawArtistId))
      ? rawArtistId
      : (rawArtistId || artistByName.get(name.toLowerCase())?.id || "");
    const finalArtistId = resolvedArtistId.slice(0, 100);

    const dedupeKey = `${name.toLowerCase()}|${role.toLowerCase()}`;
    if (seen.has(dedupeKey)) continue;
    seen.add(dedupeKey);

    const creditObj = { name, role };
    if (finalArtistId) creditObj.artistId = finalArtistId;
    normalized.push(creditObj);
  }

  if (normalized.length > 30) {
    throw new Error(`${labelPrefix} cannot exceed 30 items.`);
  }
  return normalized;
}

function renderSongCreditsUI() {
  const container = document.getElementById("songCreditsList");
  if (!container) return;
  container.innerHTML = "";
  if (state.songCredits.length === 0) {
    const empty = document.createElement("span");
    empty.className = "pill";
    empty.textContent = "No credits added";
    container.appendChild(empty);
    return;
  }

  state.songCredits.forEach((credit, idx) => {
    const row = document.createElement("div");
    row.className = "credit-row";

    const nameInput = document.createElement("input");
    nameInput.placeholder = "Contributor name (e.g. Sơn Tùng M-TP)";
    nameInput.value = credit.name || "";
    nameInput.oninput = () => {
      state.songCredits[idx].name = nameInput.value;
    };

    const roleInput = document.createElement("input");
    roleInput.placeholder = "Role (e.g. Composer, Producer)";
    roleInput.setAttribute("list", "creditRoleSuggestions");
    roleInput.value = credit.role || "";
    roleInput.oninput = () => {
      state.songCredits[idx].role = roleInput.value;
    };

    const artistSelect = document.createElement("select");
    const noneOpt = document.createElement("option");
    noneOpt.value = "";
    noneOpt.textContent = "-- No Linked Artist --";
    artistSelect.appendChild(noneOpt);
    state.artists.forEach((a) => {
      const opt = document.createElement("option");
      opt.value = a.id;
      opt.textContent = `${a.name} (${a.id})`;
      artistSelect.appendChild(opt);
    });
    artistSelect.value = credit.artistId || "";
    artistSelect.onchange = () => {
      state.songCredits[idx].artistId = artistSelect.value;
      if (artistSelect.value && !nameInput.value.trim()) {
        const matched = state.artists.find((a) => a.id === artistSelect.value);
        if (matched) {
          state.songCredits[idx].name = matched.name;
          nameInput.value = matched.name;
        }
      }
    };

    const removeBtn = document.createElement("button");
    removeBtn.type = "button";
    removeBtn.className = "danger sm";
    removeBtn.textContent = "×";
    removeBtn.title = "Remove credit";
    removeBtn.onclick = () => {
      state.songCredits.splice(idx, 1);
      renderSongCreditsUI();
    };

    row.appendChild(nameInput);
    row.appendChild(roleInput);
    row.appendChild(artistSelect);
    row.appendChild(removeBtn);
    container.appendChild(row);
  });
}

window.addSongCreditRow = (name = "", role = "", artistId = "") => {
  if (state.songCredits.length >= 30) {
    showToast("Tối đa 30 credits cho mỗi bài hát.", "warn");
    return;
  }
  state.songCredits.push({ name, role, artistId });
  renderSongCreditsUI();
};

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
  const validIds = new Set(state.artists.map((a) => a.id));
  const hasCatalog = validIds.size > 0;
  const ids = [];
  if (Array.isArray(song?.artistIds)) {
    song.artistIds.forEach((id) => {
      const clean = typeof id === "string" ? id.trim() : "";
      if (clean && !ids.includes(clean) && (!hasCatalog || validIds.has(clean))) ids.push(clean);
    });
  }
  const primaryId = typeof song?.artistId === "string" ? song.artistId.trim() : "";
  if (primaryId && !ids.includes(primaryId) && (!hasCatalog || validIds.has(primaryId))) {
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
  const artistById = new Map(state.artists.map((a) => [a.id, a.name]));
  const artistByName = new Map(state.artists.map((a) => [(a.name || "").toLowerCase(), a]));
  const nonEmptyCreditRows = state.songCredits.filter((c) => String(c.name || "").trim() || String(c.role || "").trim());
  const credits = normalizeSongCredits(nonEmptyCreditRows, artistById, artistByName, "Song Credits");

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
    credits,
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
  state.songCredits = Array.isArray(s.credits)
    ? s.credits.map((c) => ({
        name: String(c?.name || ""),
        role: String(c?.role || ""),
        artistId: String(c?.artistId || "")
      }))
    : [];
  renderSongPickersUI();
  window.onSongLyricsInput();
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
  state.songCredits = [];
  renderSongPickersUI();
  window.onSongLyricsInput();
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
      artists: ["Aurora Waves", "Neon Pulse"],
      album: "Neon Odyssey",
      durationSec: 195,
      audioUrl: "https://res.cloudinary.com/demo/video/upload/sample1.mp3",
      coverUrl: "",
      isLossless: false,
      bitrateKbps: 320,
      genres: ["Synthwave"],
      releaseDate: "2026-11-29T12:00:00Z",
      credits: [
        { name: "Aurora Waves", role: "Composer" },
        { name: "Neon Pulse", role: "Producer" }
      ]
    },
    {
      title: "Sample Track 2",
      artists: ["Aurora Waves"],
      album: "Neon Odyssey",
      durationSec: 215,
      audioUrl: "https://res.cloudinary.com/demo/video/upload/sample2.mp3",
      genres: ["Lo-Fi Chill"]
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
      const credits = normalizeSongCredits(item.credits, artistById, artistByName, `Item #${idx + 1} credits`);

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
        credits,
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
    const audioEl = document.getElementById("adminAudioElement");
    const isThisPlaying = state.player.mode === "catalog" &&
      state.player.songId === s.id &&
      audioEl &&
      !audioEl.paused;
    actTd.appendChild(
      makeBtn(isThisPlaying ? "⏸ Pause" : "▶ Play", isThisPlaying ? "secondary sm" : "sm", () => window.playCatalogSongInAdmin(s.id))
    );
    actTd.appendChild(makeBtn("Edit", "ghost sm", () => window.editSong(s.id)));
    actTd.appendChild(makeBtn("JSON", "warning sm", () => window.openJsonPatchModal("songs", s.id)));
    actTd.appendChild(makeBtn("Delete", "danger sm", () => window.deleteSong(s.id)));
    tr.appendChild(actTd);

    tbody.appendChild(tr);
  });
}
window.renderSongsTable = renderSongsTable;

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
    act.appendChild(makeBtn("JSON", "warning sm", () => window.openJsonPatchModal("artists", a.id)));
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
    act.appendChild(makeBtn("JSON", "warning sm", () => window.openJsonPatchModal("genres", g.id)));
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
    act.appendChild(makeBtn("JSON", "warning sm", () => window.openJsonPatchModal("albums", a.id)));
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
    act.appendChild(makeBtn("JSON", "warning sm", () => window.openJsonPatchModal("playlists", p.id)));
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
  songs: {
    textareaId: "batchSongsJson",
    statusId: "batchSongStatus",
    collection: "songs",
    stateKey: "songs",
    label: "Song",
    updatableFields: [
      "title", "artist", "artistId", "artistIds", "artists", "album", "albumId",
      "durationSec", "audioUrl", "coverUrl", "isLossless", "bitrateKbps",
      "lyrics", "playCount", "releaseDate", "genreIds", "genres", "credits", "ownerUid"
    ]
  },
  artists: {
    textareaId: "batchArtistsJson",
    statusId: "batchArtistsStatus",
    collection: "artists",
    stateKey: "artists",
    label: "Artist",
    updatableFields: [
      "name", "bio", "imageUrl", "monthlyListeners",
      "monthlyListenersCount", "monthlyListenersMonth", "isVerified"
    ]
  },
  genres: {
    textareaId: "batchGenresJson",
    statusId: "batchGenresStatus",
    collection: "genres",
    stateKey: "genres",
    label: "Genre",
    updatableFields: ["name", "description", "coverUrl", "songIds"]
  },
  albums: {
    textareaId: "batchAlbumsJson",
    statusId: "batchAlbumsStatus",
    collection: "albums",
    stateKey: "albums",
    label: "Album",
    updatableFields: [
      "title", "artist", "artistId", "coverUrl",
      "releaseYear", "trackCount", "durationSec", "recordLabel"
    ]
  },
  playlists: {
    textareaId: "batchPlaylistsJson",
    statusId: "batchPlaylistsStatus",
    collection: "curatedPlaylists",
    stateKey: "playlists",
    label: "Playlist",
    updatableFields: [
      "name", "description", "coverUrl", "creatorName",
      "isPublic", "isCollaborative", "isAutoSync", "songIds"
    ]
  },
  users: {
    textareaId: "batchUsersJson",
    statusId: "batchUsersStatus",
    collection: "users",
    stateKey: "users",
    label: "User",
    updatableFields: [
      "displayName", "avatarUrl", "preferredGenres", "status",
      "role", "artistId", "artistRequestStatus", "requestedArtistName"
    ]
  }
};

function hasOwn(obj, key) {
  return Object.prototype.hasOwnProperty.call(obj, key);
}

function buildPartialEntityPatch(type, docId, rawItem, context, labelPrefix) {
  const cfg = BATCH_ENTITY_CONFIG[type];
  if (!cfg) throw new Error(`Unsupported entity type: ${type}`);
  if (!rawItem || typeof rawItem !== "object" || Array.isArray(rawItem)) {
    throw new Error(`${labelPrefix}: payload must be a JSON object.`);
  }
  const existing = state[cfg.stateKey].find((x) => x.id === docId);
  if (!existing) {
    throw new Error(`${labelPrefix}: document "${docId}" not found in ${cfg.collection}.`);
  }

  const allowedSet = new Set(cfg.updatableFields);
  const ignoredMeta = new Set(["id", "uid", "createdAt", "updatedAt"]);
  const unknownKeys = Object.keys(rawItem).filter((k) => {
    if (allowedSet.has(k) || ignoredMeta.has(k)) return false;
    if (type === "users" && k === "email") return false;
    return true;
  });
  if (unknownKeys.length > 0) {
    throw new Error(`${labelPrefix}: unsupported field(s): ${unknownKeys.join(", ")}.`);
  }

  const patch = {};
  const postSyncOps = [];

  if (type === "songs") {
    if (hasOwn(rawItem, "title")) {
      const title = String(rawItem.title || "").trim();
      if (!title || title.length > 200) throw new Error(`${labelPrefix}: title must be 1..200 chars.`);
      patch.title = title;
    }

    const touchesArtist = ["artist", "artistId", "artistIds", "artists"].some((k) => hasOwn(rawItem, k));
    if (touchesArtist) {
      const rawArtistIds = hasOwn(rawItem, "artistIds")
        ? (Array.isArray(rawItem.artistIds) ? rawItem.artistIds.map((x) => String(x).trim()).filter(Boolean) : [])
        : (hasOwn(rawItem, "artistId")
          ? (rawItem.artistId ? [String(rawItem.artistId).trim()] : [])
          : (hasOwn(rawItem, "artists") || hasOwn(rawItem, "artist") ? [] : resolveSongArtistInfo(existing).artistIds));
      const rawArtistNames = hasOwn(rawItem, "artists")
        ? (Array.isArray(rawItem.artists) ? rawItem.artists.map((x) => String(x).trim()).filter(Boolean) : [])
        : (hasOwn(rawItem, "artist")
          ? String(rawItem.artist || "").split(",").map((x) => x.trim()).filter(Boolean)
          : []);
      const resolvedArtistIds = [...new Set([
        ...rawArtistIds.filter((aid) => context.artistById.has(aid)),
        ...rawArtistNames.map((an) => context.artistByName.get(an.toLowerCase())?.id).filter(Boolean),
        ...rawArtistIds
      ])].slice(0, 20);
      const resolvedArtistNames = [...new Set([
        ...resolvedArtistIds.map((aid) => context.artistById.get(aid)).filter(Boolean),
        ...rawArtistNames
      ])].slice(0, 20);
      const artist = resolvedArtistNames.join(", ").slice(0, 200);
      const primaryArtistId = String(
        (hasOwn(rawItem, "artistId") ? rawItem.artistId : "") ||
        resolvedArtistIds[0] ||
        (artist ? slug(artist, "art") : "")
      ).trim().slice(0, 100);
      if (!artist) throw new Error(`${labelPrefix}: artist/artists cannot be empty.`);
      patch.artist = artist;
      patch.artistId = primaryArtistId;
      patch.artistIds = resolvedArtistIds;
      patch.artists = resolvedArtistNames;
    }

    if (hasOwn(rawItem, "album")) {
      const album = String(rawItem.album || "Single").trim() || "Single";
      if (album.length > 200) throw new Error(`${labelPrefix}: album must be <= 200 chars.`);
      patch.album = album;
      if (!hasOwn(rawItem, "albumId")) {
        const matchedAlbum = state.albums.find((a) => (a.title || "").toLowerCase() === album.toLowerCase());
        patch.albumId = String(matchedAlbum?.id || slug(album, "alb")).slice(0, 100);
      }
    }
    if (hasOwn(rawItem, "albumId")) {
      const albumId = String(rawItem.albumId || "").trim();
      if (albumId.length > 100) throw new Error(`${labelPrefix}: albumId must be <= 100 chars.`);
      patch.albumId = albumId;
    }
    if (hasOwn(rawItem, "durationSec")) {
      const durationSec = parseInt(rawItem.durationSec, 10);
      if (!Number.isInteger(durationSec) || durationSec < 0 || durationSec > 86400) {
        throw new Error(`${labelPrefix}: durationSec must be integer 0..86400.`);
      }
      patch.durationSec = durationSec;
    }
    if (hasOwn(rawItem, "audioUrl")) {
      const audioUrl = String(rawItem.audioUrl || "").trim();
      if (!/^https?:\/\//.test(audioUrl) || audioUrl.length > 2048) {
        throw new Error(`${labelPrefix}: audioUrl must be valid http(s) URL.`);
      }
      patch.audioUrl = audioUrl;
    }
    if (hasOwn(rawItem, "coverUrl")) {
      const coverUrl = String(rawItem.coverUrl || "").trim();
      if (coverUrl && (!/^https?:\/\//.test(coverUrl) || coverUrl.length > 2048)) {
        throw new Error(`${labelPrefix}: coverUrl must be empty or valid http(s) URL.`);
      }
      patch.coverUrl = coverUrl;
    }
    if (hasOwn(rawItem, "isLossless")) {
      if (typeof rawItem.isLossless !== "boolean") throw new Error(`${labelPrefix}: isLossless must be boolean.`);
      patch.isLossless = rawItem.isLossless;
    }
    if (hasOwn(rawItem, "bitrateKbps")) {
      const bitrate = parseInt(rawItem.bitrateKbps, 10);
      if (!Number.isInteger(bitrate) || bitrate < 0 || bitrate > 10000) {
        throw new Error(`${labelPrefix}: bitrateKbps must be integer 0..10000.`);
      }
      patch.bitrateKbps = bitrate;
    }
    if (hasOwn(rawItem, "playCount")) {
      const playCount = parseInt(rawItem.playCount, 10);
      if (!Number.isInteger(playCount) || playCount < 0) {
        throw new Error(`${labelPrefix}: playCount must be integer >= 0.`);
      }
      patch.playCount = playCount;
    }
    if (hasOwn(rawItem, "lyrics")) {
      if (rawItem.lyrics === null) {
        patch.lyrics = null;
      } else {
        const lyrics = String(rawItem.lyrics);
        if (lyrics.length > 20000) throw new Error(`${labelPrefix}: lyrics must be <= 20000 chars.`);
        patch.lyrics = lyrics;
      }
    }
    if (hasOwn(rawItem, "ownerUid")) {
      if (rawItem.ownerUid === null) {
        patch.ownerUid = null;
      } else {
        const ownerUid = String(rawItem.ownerUid).trim();
        if (ownerUid.length > 128) throw new Error(`${labelPrefix}: ownerUid must be <= 128 chars.`);
        patch.ownerUid = ownerUid;
      }
    }
    if (hasOwn(rawItem, "releaseDate")) {
      if (rawItem.releaseDate === null || rawItem.releaseDate === "") {
        patch.releaseDate = null;
      } else {
        const d = parseDateString(rawItem.releaseDate, `${labelPrefix} releaseDate`);
        patch.releaseDate = d ? Timestamp.fromDate(d) : null;
      }
    }
    if (hasOwn(rawItem, "credits")) {
      patch.credits = rawItem.credits === null
        ? null
        : normalizeSongCredits(rawItem.credits, context.artistById, context.artistByName, `${labelPrefix} credits`);
    }
    if (hasOwn(rawItem, "genreIds") || hasOwn(rawItem, "genres")) {
      const rawIds = Array.isArray(rawItem.genreIds) ? rawItem.genreIds.map(String) : [];
      const rawNames = Array.isArray(rawItem.genres) ? rawItem.genres.map(String) : [];
      const resolvedIds = [...new Set([
        ...rawIds.filter((gid) => context.genreById.has(gid)),
        ...rawNames.map((gn) => context.genreByName.get(gn.toLowerCase())?.id).filter(Boolean)
      ])].slice(0, 20);
      const resolvedNames = [...new Set([
        ...resolvedIds.map((gid) => context.genreById.get(gid)).filter(Boolean),
        ...rawNames.map((s) => s.trim()).filter(Boolean)
      ])].slice(0, 20);
      patch.genreIds = resolvedIds;
      patch.genres = resolvedNames;

      const prevGenreSet = new Set(resolveSongGenreInfo(existing).genreIds);
      postSyncOps.push(async () => {
        await syncGenresCollectionForSongs([docId], new Map([[docId, prevGenreSet]]), resolvedIds);
      });
    }
  } else if (type === "artists") {
    if (hasOwn(rawItem, "name")) {
      const name = String(rawItem.name || "").trim();
      if (!name || name.length > 200) throw new Error(`${labelPrefix}: name must be 1..200 chars.`);
      patch.name = name;
    }
    if (hasOwn(rawItem, "bio")) {
      patch.bio = String(rawItem.bio ?? "").slice(0, 5000);
    }
    if (hasOwn(rawItem, "imageUrl")) {
      const imageUrl = String(rawItem.imageUrl || "").trim();
      if (imageUrl && (!/^https?:\/\//.test(imageUrl) || imageUrl.length > 2048)) {
        throw new Error(`${labelPrefix}: invalid imageUrl.`);
      }
      patch.imageUrl = imageUrl;
    }
    if (hasOwn(rawItem, "monthlyListeners")) {
      const label = String(rawItem.monthlyListeners ?? "0").slice(0, 50);
      patch.monthlyListeners = label;
      if (!hasOwn(rawItem, "monthlyListenersCount")) {
        patch.monthlyListenersCount = parseMonthlyListenersCount(label);
      }
      if (!hasOwn(rawItem, "monthlyListenersMonth")) {
        patch.monthlyListenersMonth = getCurrentUtcYearMonth();
      }
    }
    if (hasOwn(rawItem, "monthlyListenersCount")) {
      const count = parseInt(rawItem.monthlyListenersCount, 10);
      if (!Number.isInteger(count) || count < 0) {
        throw new Error(`${labelPrefix}: monthlyListenersCount must be integer >= 0.`);
      }
      patch.monthlyListenersCount = count;
    }
    if (hasOwn(rawItem, "monthlyListenersMonth")) {
      const month = String(rawItem.monthlyListenersMonth || "").trim();
      if (!/^[0-9]{4}-[0-9]{2}$/.test(month)) {
        throw new Error(`${labelPrefix}: monthlyListenersMonth must match YYYY-MM.`);
      }
      patch.monthlyListenersMonth = month;
    }
    if (hasOwn(rawItem, "isVerified")) {
      if (typeof rawItem.isVerified !== "boolean") throw new Error(`${labelPrefix}: isVerified must be boolean.`);
      patch.isVerified = rawItem.isVerified;
    }
  } else if (type === "genres") {
    if (hasOwn(rawItem, "name")) {
      const name = String(rawItem.name || "").trim();
      if (!name || name.length > 100) throw new Error(`${labelPrefix}: name must be 1..100 chars.`);
      patch.name = name;
    }
    if (hasOwn(rawItem, "description")) {
      patch.description = String(rawItem.description ?? "").slice(0, 1000);
    }
    if (hasOwn(rawItem, "coverUrl")) {
      const coverUrl = String(rawItem.coverUrl || "").trim();
      if (coverUrl && (!/^https?:\/\//.test(coverUrl) || coverUrl.length > 2048)) {
        throw new Error(`${labelPrefix}: invalid coverUrl.`);
      }
      patch.coverUrl = coverUrl;
    }
    if (hasOwn(rawItem, "songIds")) {
      if (!Array.isArray(rawItem.songIds)) throw new Error(`${labelPrefix}: songIds must be an array.`);
      patch.songIds = [...new Set(rawItem.songIds.map(String))].slice(0, 500);
    }
  } else if (type === "albums") {
    if (hasOwn(rawItem, "title")) {
      const title = String(rawItem.title || "").trim();
      if (!title || title.length > 200) throw new Error(`${labelPrefix}: title must be 1..200 chars.`);
      patch.title = title;
    }
    if (hasOwn(rawItem, "artist")) {
      const artist = String(rawItem.artist || "").trim();
      if (!artist || artist.length > 200) throw new Error(`${labelPrefix}: artist must be 1..200 chars.`);
      patch.artist = artist;
      if (!hasOwn(rawItem, "artistId")) {
        const matched = state.artists.find((a) => (a.name || "").toLowerCase() === artist.toLowerCase());
        patch.artistId = String(matched?.id || slug(artist, "art")).slice(0, 100);
      }
    }
    if (hasOwn(rawItem, "artistId")) {
      const artistId = String(rawItem.artistId || "").trim();
      if (artistId.length > 100) throw new Error(`${labelPrefix}: artistId must be <= 100 chars.`);
      patch.artistId = artistId;
    }
    if (hasOwn(rawItem, "coverUrl")) {
      const coverUrl = String(rawItem.coverUrl || "").trim();
      if (coverUrl && (!/^https?:\/\//.test(coverUrl) || coverUrl.length > 2048)) {
        throw new Error(`${labelPrefix}: invalid coverUrl.`);
      }
      patch.coverUrl = coverUrl;
    }
    if (hasOwn(rawItem, "releaseYear")) {
      const year = parseInt(rawItem.releaseYear, 10);
      if (!Number.isInteger(year) || year < 1900 || year > 2100) {
        throw new Error(`${labelPrefix}: releaseYear must be 1900..2100.`);
      }
      patch.releaseYear = year;
    }
    if (hasOwn(rawItem, "trackCount")) {
      const tc = parseInt(rawItem.trackCount, 10);
      if (!Number.isInteger(tc) || tc < 0 || tc > 1000) {
        throw new Error(`${labelPrefix}: trackCount must be 0..1000.`);
      }
      patch.trackCount = tc;
    }
    if (hasOwn(rawItem, "durationSec")) {
      const dur = parseInt(rawItem.durationSec, 10);
      if (!Number.isInteger(dur) || dur < 0 || dur > 604800) {
        throw new Error(`${labelPrefix}: durationSec must be 0..604800.`);
      }
      patch.durationSec = dur;
    }
    if (hasOwn(rawItem, "recordLabel")) {
      patch.recordLabel = String(rawItem.recordLabel ?? "").slice(0, 200);
    }
  } else if (type === "playlists") {
    if (hasOwn(rawItem, "name")) {
      const name = String(rawItem.name || "").trim();
      if (!name || name.length > 100) throw new Error(`${labelPrefix}: name must be 1..100 chars.`);
      patch.name = name;
    }
    if (hasOwn(rawItem, "description")) {
      patch.description = String(rawItem.description ?? "").slice(0, 1000);
    }
    if (hasOwn(rawItem, "coverUrl")) {
      const coverUrl = String(rawItem.coverUrl || "").trim();
      if (coverUrl && (!/^https?:\/\//.test(coverUrl) || coverUrl.length > 2048)) {
        throw new Error(`${labelPrefix}: invalid coverUrl.`);
      }
      patch.coverUrl = coverUrl;
    }
    if (hasOwn(rawItem, "creatorName")) {
      const creatorName = String(rawItem.creatorName || "").trim();
      if (!creatorName || creatorName.length > 100) throw new Error(`${labelPrefix}: creatorName must be 1..100 chars.`);
      patch.creatorName = creatorName;
    }
    if (hasOwn(rawItem, "isPublic")) {
      if (typeof rawItem.isPublic !== "boolean") throw new Error(`${labelPrefix}: isPublic must be boolean.`);
      patch.isPublic = rawItem.isPublic;
    }
    if (hasOwn(rawItem, "isCollaborative")) {
      if (typeof rawItem.isCollaborative !== "boolean") throw new Error(`${labelPrefix}: isCollaborative must be boolean.`);
      patch.isCollaborative = rawItem.isCollaborative;
    }
    if (hasOwn(rawItem, "isAutoSync")) {
      if (typeof rawItem.isAutoSync !== "boolean") throw new Error(`${labelPrefix}: isAutoSync must be boolean.`);
      patch.isAutoSync = rawItem.isAutoSync;
    }
    if (hasOwn(rawItem, "songIds")) {
      if (!Array.isArray(rawItem.songIds)) throw new Error(`${labelPrefix}: songIds must be an array.`);
      patch.songIds = [...new Set(rawItem.songIds.map(String))].slice(0, 500);
    }
  } else if (type === "users") {
    if (hasOwn(rawItem, "email") && String(rawItem.email || "").trim() !== (existing.email || "")) {
      throw new Error(`${labelPrefix}: email is immutable in Firestore and cannot be changed.`);
    }
    if (hasOwn(rawItem, "displayName")) {
      const displayName = String(rawItem.displayName || "").trim();
      if (!displayName || displayName.length > 100) throw new Error(`${labelPrefix}: displayName must be 1..100 chars.`);
      patch.displayName = displayName;
    }
    if (hasOwn(rawItem, "avatarUrl")) {
      if (rawItem.avatarUrl === null) {
        patch.avatarUrl = null;
      } else {
        const avatarUrl = String(rawItem.avatarUrl || "").trim();
        if (avatarUrl && (!/^https?:\/\//.test(avatarUrl) || avatarUrl.length > 2048)) {
          throw new Error(`${labelPrefix}: invalid avatarUrl.`);
        }
        patch.avatarUrl = avatarUrl;
      }
    }
    if (hasOwn(rawItem, "preferredGenres")) {
      if (!Array.isArray(rawItem.preferredGenres)) throw new Error(`${labelPrefix}: preferredGenres must be an array.`);
      patch.preferredGenres = rawItem.preferredGenres.map(String).slice(0, 30);
    }
    if (hasOwn(rawItem, "role")) {
      if (!["user", "artist", "admin"].includes(rawItem.role)) {
        throw new Error(`${labelPrefix}: role must be user | artist | admin.`);
      }
      patch.role = rawItem.role;
    }
    if (hasOwn(rawItem, "status")) {
      if (!["active", "suspended", "deactivated"].includes(rawItem.status)) {
        throw new Error(`${labelPrefix}: status must be active | suspended | deactivated.`);
      }
      patch.status = rawItem.status;
    }
    if (hasOwn(rawItem, "artistId")) {
      if (rawItem.artistId === null || rawItem.artistId === "") {
        patch.artistId = null;
      } else {
        const artistId = String(rawItem.artistId).trim();
        if (artistId.length > 100) throw new Error(`${labelPrefix}: artistId must be <= 100 chars.`);
        patch.artistId = artistId;
      }
    }
    if (hasOwn(rawItem, "artistRequestStatus")) {
      if (rawItem.artistRequestStatus !== null && !["none", "pending", "approved", "rejected"].includes(rawItem.artistRequestStatus)) {
        throw new Error(`${labelPrefix}: invalid artistRequestStatus.`);
      }
      patch.artistRequestStatus = rawItem.artistRequestStatus;
    }
    if (hasOwn(rawItem, "requestedArtistName")) {
      if (rawItem.requestedArtistName === null) {
        patch.requestedArtistName = null;
      } else {
        const name = String(rawItem.requestedArtistName).trim();
        if (name.length > 200) throw new Error(`${labelPrefix}: requestedArtistName must be <= 200 chars.`);
        patch.requestedArtistName = name;
      }
    }
  }

  if (Object.keys(patch).length === 0) {
    throw new Error(`${labelPrefix}: no updatable fields found in JSON.`);
  }
  patch.updatedAt = serverTimestamp();
  return { docId, patch, postSyncOps };
}

async function applyJsonUpdates(type, entries, statusElementId) {
  if (!requireDb()) return false;
  const cfg = BATCH_ENTITY_CONFIG[type];
  if (!cfg) return false;

  const context = {
    artistById: new Map(state.artists.map((a) => [a.id, a.name])),
    artistByName: new Map(state.artists.map((a) => [(a.name || "").toLowerCase(), a])),
    genreById: new Map(state.genres.map((g) => [g.id, g.name])),
    genreByName: new Map(state.genres.map((g) => [(g.name || "").toLowerCase(), g]))
  };

  const built = entries.map(({ docId, item, label }) =>
    buildPartialEntityPatch(type, docId, item, context, label)
  );

  const ops = built.map(({ docId, patch }) => (b) => b.update(doc(db, cfg.collection, docId), patch));
  await commitBatches(ops);
  for (const item of built) {
    for (const fn of item.postSyncOps) {
      await fn();
    }
  }
  await window.refreshAllData({ rethrowOnError: true });
  const msg = `Merged JSON update for ${built.length} ${cfg.label.toLowerCase()} document(s).`;
  setStatus(statusElementId, msg);
  showToast(msg);
  return true;
}

window.batchUpdateEntities = async (type) => {
  if (!requireDb()) return;
  const cfg = BATCH_ENTITY_CONFIG[type];
  if (!cfg) return;
  try {
    const raw = document.getElementById(cfg.textareaId).value.trim();
    if (!raw) throw new Error("JSON input is empty.");
    const parsed = JSON.parse(raw);
    const items = Array.isArray(parsed) ? parsed : (parsed && typeof parsed === "object" ? [parsed] : null);
    if (!items || items.length === 0) {
      throw new Error("JSON must be a non-empty array or object.");
    }

    const entries = items.map((item, idx) => {
      const docId = String(item?.id || (type === "users" ? item?.uid : "") || "").trim();
      if (!docId) {
        throw new Error(`Item #${idx + 1}: missing document "id"${type === "users" ? ' (or "uid")' : ""}.`);
      }
      return { docId, item, label: `Item #${idx + 1}` };
    });

    await applyJsonUpdates(type, entries, cfg.statusId);
  } catch (e) {
    reportStatusError(cfg.statusId, "JSON update failed", e);
  }
};

window.openJsonPatchModal = (type, docId) => {
  const cfg = BATCH_ENTITY_CONFIG[type];
  if (!cfg) return;
  state.jsonPatchContext = { type, docId };
  document.getElementById("jsonPatchModalTitle").textContent = `Update ${cfg.label} JSON (Merge): ${docId}`;
  document.getElementById("jsonPatchModalHint").textContent =
    `Chỉ các trường có mặt trong JSON mới được cập nhật; trường không ghi sẽ giữ nguyên. Allowed fields: ${cfg.updatableFields.join(", ")}.`;
  document.getElementById("jsonPatchModalInput").value = "{\n  \n}";
  setStatus("jsonPatchModalStatus", "");
  document.getElementById("jsonPatchModalBackdrop").classList.add("open");
};

window.closeJsonPatchModal = () => {
  state.jsonPatchContext = null;
  document.getElementById("jsonPatchModalBackdrop").classList.remove("open");
};

window.loadCurrentFieldsIntoJsonPatchModal = () => {
  const ctx = state.jsonPatchContext;
  if (!ctx) return;
  const cfg = BATCH_ENTITY_CONFIG[ctx.type];
  const existing = state[cfg.stateKey].find((x) => x.id === ctx.docId);
  if (!existing) return;

  const snapshot = {};
  cfg.updatableFields.forEach((field) => {
    if (!hasOwn(existing, field)) return;
    const val = existing[field];
    if (field === "releaseDate") {
      snapshot[field] = val && typeof val.toDate === "function" ? val.toDate().toISOString() : null;
    } else {
      snapshot[field] = val;
    }
  });
  document.getElementById("jsonPatchModalInput").value = JSON.stringify(snapshot, null, 2);
};

window.applyJsonPatchModal = async () => {
  const ctx = state.jsonPatchContext;
  if (!ctx) return;
  const cfg = BATCH_ENTITY_CONFIG[ctx.type];
  try {
    const raw = document.getElementById("jsonPatchModalInput").value.trim();
    if (!raw) throw new Error("JSON input is empty.");
    const parsed = JSON.parse(raw);
    if (!parsed || typeof parsed !== "object" || Array.isArray(parsed)) {
      throw new Error("Payload must be a single JSON object { ... }.");
    }
    const bodyId = String(parsed.id || (ctx.type === "users" ? parsed.uid : "") || "").trim();
    if (bodyId && bodyId !== ctx.docId) {
      throw new Error(`JSON id "${bodyId}" does not match target document "${ctx.docId}".`);
    }
    await applyJsonUpdates(ctx.type, [{ docId: ctx.docId, item: parsed, label: ctx.docId }], cfg.statusId);
    window.closeJsonPatchModal();
  } catch (e) {
    reportStatusError("jsonPatchModalStatus", "JSON update failed", e);
  }
};

function serializeCollectionForExport(type, { compact = true, filteredOnly = false } = {}) {
  const isoOrNull = (ts) => (ts && typeof ts.toDate === "function" ? ts.toDate().toISOString() : null);

  if (type === "songs") {
    const rows = filteredOnly ? getFilteredSongsTableRows() : state.songs;
    return rows.map((s) => {
      const artistInfo = resolveSongArtistInfo(s);
      const genreInfo = resolveSongGenreInfo(s);
      const credits = Array.isArray(s.credits) ? s.credits : [];
      if (compact) {
        return {
          id: s.id,
          title: s.title || "",
          artists: artistInfo.artists,
          album: s.album || "Single",
          genres: genreInfo.genres,
          durationSec: s.durationSec ?? 0,
          credits
        };
      }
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
        credits,
        genreIds: genreInfo.genreIds,
        genres: genreInfo.genres,
        playCount: s.playCount ?? 0,
        releaseDate: isoOrNull(s.releaseDate)
      };
    });
  }

  if (type === "artists") {
    return state.artists.map((a) => {
      const songCount = state.songs.filter((s) => resolveSongArtistInfo(s).artistIds.includes(a.id)).length;
      if (compact) {
        return {
          id: a.id,
          name: a.name || "",
          monthlyListeners: a.monthlyListeners || "0",
          isVerified: Boolean(a.isVerified),
          songCount
        };
      }
      return {
        id: a.id,
        name: a.name || "",
        bio: a.bio || "",
        imageUrl: a.imageUrl || "",
        monthlyListeners: a.monthlyListeners || "0",
        monthlyListenersCount: a.monthlyListenersCount ?? 0,
        monthlyListenersMonth: a.monthlyListenersMonth || "",
        isVerified: Boolean(a.isVerified),
        songCount
      };
    });
  }

  if (type === "genres") {
    return state.genres.map((g) => {
      const linkedSongIds = [...new Set([
        ...(Array.isArray(g.songIds) ? g.songIds : []),
        ...state.songs.filter((s) => resolveSongGenreInfo(s).genreIds.includes(g.id)).map((s) => s.id)
      ])];
      if (compact) {
        return {
          id: g.id,
          name: g.name || "",
          description: g.description || "",
          songCount: linkedSongIds.length,
          songIds: linkedSongIds
        };
      }
      return {
        id: g.id,
        name: g.name || "",
        description: g.description || "",
        coverUrl: g.coverUrl || "",
        songCount: linkedSongIds.length,
        songIds: Array.isArray(g.songIds) ? g.songIds : []
      };
    });
  }

  if (type === "albums") {
    return state.albums.map((a) => {
      const songCount = state.songs.filter((s) => s.albumId === a.id).length;
      if (compact) {
        return {
          id: a.id,
          title: a.title || "",
          artist: a.artist || "",
          releaseYear: a.releaseYear ?? 2026,
          recordLabel: a.recordLabel || "",
          songCount
        };
      }
      return {
        id: a.id,
        title: a.title || "",
        artist: a.artist || "",
        artistId: a.artistId || "",
        coverUrl: a.coverUrl || "",
        releaseYear: a.releaseYear ?? 2026,
        trackCount: a.trackCount ?? 0,
        durationSec: a.durationSec ?? 0,
        recordLabel: a.recordLabel || "",
        songCount
      };
    });
  }

  if (type === "playlists") {
    return state.playlists.map((p) => {
      const songIds = Array.isArray(p.songIds) ? p.songIds : [];
      if (compact) {
        return {
          id: p.id,
          name: p.name || "",
          creatorName: p.creatorName || "Melodia Studio",
          isPublic: p.isPublic !== false,
          songCount: songIds.length,
          songIds
        };
      }
      return {
        id: p.id,
        name: p.name || "",
        description: p.description || "",
        coverUrl: p.coverUrl || "",
        creatorName: p.creatorName || "Melodia Studio",
        isPublic: p.isPublic !== false,
        isCollaborative: Boolean(p.isCollaborative),
        isAutoSync: p.isAutoSync !== false,
        songCount: songIds.length,
        songIds
      };
    });
  }

  if (type === "users") {
    const rows = filteredOnly ? getFilteredUsersTableRows() : state.users;
    return rows.map((u) => {
      if (compact) {
        return {
          id: u.id,
          displayName: u.displayName || "",
          email: u.email || "",
          role: u.role || "user",
          status: u.status || "active",
          artistId: u.artistId || null,
          artistRequestStatus: u.artistRequestStatus || "none",
          preferredGenres: Array.isArray(u.preferredGenres) ? u.preferredGenres : []
        };
      }
      return {
        id: u.id,
        displayName: u.displayName || "",
        email: u.email || "",
        role: u.role || "user",
        status: u.status || "active",
        avatarUrl: u.avatarUrl || "",
        artistId: u.artistId || null,
        artistRequestStatus: u.artistRequestStatus || "none",
        requestedArtistName: u.requestedArtistName || null,
        preferredGenres: Array.isArray(u.preferredGenres) ? u.preferredGenres : []
      };
    });
  }

  return [];
}

window.openExportJsonModal = (type) => {
  const cfg = BATCH_ENTITY_CONFIG[type];
  if (!cfg) return;
  state.exportJsonContext = { type };

  const supportsFilter = type === "songs" || type === "users";
  const totalCount = state[cfg.stateKey].length;
  const filteredCount = type === "songs"
    ? getFilteredSongsTableRows().length
    : (type === "users" ? getFilteredUsersTableRows().length : totalCount);
  const hasActiveFilter = supportsFilter && filteredCount !== totalCount;

  document.getElementById("exportJsonModalTitle").textContent = `Export ${cfg.collection} JSON`;
  document.getElementById("exportJsonCompactCb").checked = true;
  document.getElementById("exportJsonFilteredWrap").style.display = hasActiveFilter ? "inline-flex" : "none";
  document.getElementById("exportJsonFilteredCb").checked = hasActiveFilter;
  document.getElementById("exportJsonFilteredCount").textContent = `${filteredCount}/${totalCount}`;
  setStatus("exportJsonModalStatus", "");

  window.renderExportJsonModal();
  document.getElementById("exportJsonModalBackdrop").classList.add("open");
};

window.renderExportJsonModal = () => {
  const ctx = state.exportJsonContext;
  if (!ctx) return;
  const compact = document.getElementById("exportJsonCompactCb").checked;
  const filteredWrapVisible = document.getElementById("exportJsonFilteredWrap").style.display !== "none";
  const filteredOnly = filteredWrapVisible && document.getElementById("exportJsonFilteredCb").checked;

  const data = serializeCollectionForExport(ctx.type, { compact, filteredOnly });
  document.getElementById("exportJsonOutput").value = JSON.stringify(data, null, 2);
  setStatus("exportJsonModalStatus", `Ready: ${data.length} item(s)${compact ? " (Compact AI mode)" : " (Full mode)"}.`);
};

window.closeExportJsonModal = () => {
  state.exportJsonContext = null;
  document.getElementById("exportJsonModalBackdrop").classList.remove("open");
};

window.copyExportJson = async () => {
  const textarea = document.getElementById("exportJsonOutput");
  const jsonText = textarea.value;
  textarea.focus();
  textarea.select();
  try {
    if (navigator.clipboard && navigator.clipboard.writeText) {
      await navigator.clipboard.writeText(jsonText);
      setStatus("exportJsonModalStatus", "Copied JSON to clipboard.");
      showToast("Copied JSON to clipboard.");
      return;
    }
  } catch (_) {
    // Fallback already selected textarea
  }
  setStatus("exportJsonModalStatus", "Selected JSON — press Ctrl+C to copy.");
};

window.downloadExportJson = () => {
  const ctx = state.exportJsonContext;
  if (!ctx) return;
  const cfg = BATCH_ENTITY_CONFIG[ctx.type];
  const compact = document.getElementById("exportJsonCompactCb").checked;
  const jsonText = document.getElementById("exportJsonOutput").value;
  const blob = new Blob([jsonText], { type: "application/json;charset=utf-8" });
  const url = URL.createObjectURL(blob);
  const a = document.createElement("a");
  a.href = url;
  a.download = `melodia_${cfg.collection}_${compact ? "compact" : "full"}.json`;
  document.body.appendChild(a);
  a.click();
  a.remove();
  URL.revokeObjectURL(url);
  showToast(`Downloaded ${a.download}`);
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

function getFilteredUsersTableRows() {
  const q = (document.getElementById("usersSearchInput")?.value || "").trim().toLowerCase();
  const filter = document.getElementById("usersRoleFilter")?.value || "";
  return state.users.filter((u) => {
    if (filter === "pending" && u.artistRequestStatus !== "pending") return false;
    if (filter && filter !== "pending" && (u.role || "user") !== filter) return false;
    if (!q) return true;
    return (u.displayName || "").toLowerCase().includes(q) ||
      (u.email || "").toLowerCase().includes(q) ||
      (u.requestedArtistName || "").toLowerCase().includes(q) ||
      (u.artistId || "").toLowerCase().includes(q);
  });
}

window.renderUsersTable = () => {
  const filtered = getFilteredUsersTableRows();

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
    act.appendChild(makeBtn("JSON", "warning sm", () => window.openJsonPatchModal("users", u.id)));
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

// ==================== ADMIN AUDIO PLAYER & LRC SYNC PREVIEW ====================

const ADMIN_DEFAULT_COVER = "data:image/svg+xml;utf8,<svg xmlns='http://www.w3.org/2000/svg' width='44' height='44'><rect width='44' height='44' rx='8' fill='%23242136'/><text x='50%' y='56%' text-anchor='middle' font-size='20' fill='%237f5af0'>&#9835;</text></svg>";
const LRC_TAG_REGEX = /\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?\]/g;
const LRC_META_REGEX = /^\[[a-zA-Z]+:.*\]$/;
let playerSyncFrameId = null;

function parseAdminLyrics(lrcText) {
  const raw = String(lrcText || "");
  if (!raw.trim()) return { lines: [], isSynced: false };
  const normalized = raw.replace(/\\r\\n/g, "\n").replace(/\\n/g, "\n");
  const rawLines = normalized.split(/\r?\n/);
  const syncedLines = [];

  for (const rawLine of rawLines) {
    const line = rawLine.trim();
    if (!line) continue;
    LRC_TAG_REGEX.lastIndex = 0;
    const matches = [...line.matchAll(LRC_TAG_REGEX)];
    if (matches.length > 0) {
      const last = matches[matches.length - 1];
      const text = line.slice(last.index + last[0].length).trim();
      if (text) {
        for (const m of matches) {
          const min = parseInt(m[1], 10) || 0;
          const sec = parseInt(m[2], 10) || 0;
          const frac = m[3] || "";
          const ms = frac ? (parseInt(frac.padEnd(3, "0").slice(0, 3), 10) || 0) : 0;
          syncedLines.push({ timestampMs: (min * 60 + sec) * 1000 + ms, text });
        }
      }
    }
  }

  if (syncedLines.length > 0) {
    syncedLines.sort((a, b) => a.timestampMs - b.timestampMs);
    return { lines: syncedLines, isSynced: true };
  }

  const plainLines = rawLines
    .map((l) => l.trim())
    .filter((l) => l && !LRC_META_REGEX.test(l))
    .map((text) => ({ timestampMs: 0, text }));
  return { lines: plainLines, isSynced: false };
}

function formatLrcTimestamp(seconds, includeBrackets = true) {
  const safeMs = Math.max(0, Math.round((Number(seconds) || 0) * 1000));
  const totalSec = Math.floor(safeMs / 1000);
  const mins = Math.floor(totalSec / 60);
  const secs = totalSec % 60;
  const centis = Math.floor((safeMs % 1000) / 10);
  const body = `${String(mins).padStart(2, "0")}:${String(secs).padStart(2, "0")}.${String(centis).padStart(3, "0")}`;
  return includeBrackets ? `[${body}]` : body;
}

function findActiveLyricIndex(parsed, positionMs) {
  if (!parsed || !parsed.isSynced || !parsed.lines.length) return -1;
  let active = -1;
  for (let i = 0; i < parsed.lines.length; i++) {
    if (positionMs >= parsed.lines[i].timestampMs) {
      active = i;
    } else {
      break;
    }
  }
  return active;
}

function renderLyricsLinesInto(containerEl, parsed, emptyHintText) {
  if (!containerEl) return;
  containerEl.innerHTML = "";
  if (!parsed.lines.length) {
    const emptyEl = document.createElement("div");
    emptyEl.className = "hint";
    emptyEl.style.padding = "8px";
    emptyEl.textContent = emptyHintText;
    containerEl.appendChild(emptyEl);
    return;
  }

  parsed.lines.forEach((line, idx) => {
    const row = document.createElement("div");
    row.className = "lyric-line";
    row.dataset.lyricIndex = String(idx);

    const timeSpan = document.createElement("span");
    timeSpan.className = "lyric-time";
    timeSpan.textContent = parsed.isSynced ? formatLrcTimestamp(line.timestampMs / 1000) : `[#${idx + 1}]`;

    const textSpan = document.createElement("span");
    textSpan.textContent = line.text;

    row.appendChild(timeSpan);
    row.appendChild(textSpan);

    if (parsed.isSynced) {
      row.title = `Nhấn để tua tới ${formatLrcTimestamp(line.timestampMs / 1000)}`;
      row.onclick = () => seekAdminAudioToMs(line.timestampMs);
    }
    containerEl.appendChild(row);
  });
}

function seekAdminAudioToMs(timestampMs) {
  const audioEl = document.getElementById("adminAudioElement");
  if (!audioEl || !audioEl.src) {
    showToast("Hãy bấm Play hoặc Nghe thử một bài hát trước khi tua lời.", "warn");
    return;
  }
  const targetSec = Math.max(0, timestampMs / 1000);
  audioEl.currentTime = targetSec;
  if (audioEl.paused) {
    audioEl.play().catch((err) => {
      setStatus("adminPlayerStatus", "Không thể phát audio: " + err.message, true);
    });
  }
  syncAdminLyricsHighlight(true);
}

function applyHighlightToContainer(containerEl, activeIdx, shouldScroll) {
  if (!containerEl) return;
  const rows = containerEl.querySelectorAll(".lyric-line");
  let activeRow = null;
  rows.forEach((row) => {
    const idx = Number(row.dataset.lyricIndex);
    const isMatch = idx === activeIdx;
    row.classList.toggle("active", isMatch);
    if (isMatch) activeRow = row;
  });
  if (shouldScroll && activeRow) {
    activeRow.scrollIntoView({ block: "nearest", behavior: "smooth" });
  }
}

function syncAdminLyricsHighlight(forceScroll = false) {
  const audioEl = document.getElementById("adminAudioElement");
  const currentSec = audioEl ? (audioEl.currentTime || 0) : 0;
  const currentMs = currentSec * 1000;
  const formattedTag = formatLrcTimestamp(currentSec);

  const playerTs = document.getElementById("adminPlayerTimestamp");
  if (playerTs) playerTs.textContent = formattedTag;

  const formTs = document.getElementById("formLyricsTimeBadge");
  if (formTs) formTs.textContent = formattedTag;

  const drawerList = document.getElementById("adminPlayerLyricsList");
  const drawerActive = findActiveLyricIndex(state.player.parsedLyrics, currentMs);
  const drawerChanged = drawerActive !== state.player.activeLineIndex;
  state.player.activeLineIndex = drawerActive;
  applyHighlightToContainer(drawerList, drawerActive, forceScroll || drawerChanged);

  const formParsed = parseAdminLyrics(document.getElementById("songLyrics")?.value || "");
  const formActive = findActiveLyricIndex(formParsed, currentMs);
  applyHighlightToContainer(document.getElementById("formLyricsPreviewList"), formActive, forceScroll || drawerChanged);
}

function startAdminSyncLoop() {
  if (playerSyncFrameId !== null) return;
  const step = () => {
    const audioEl = document.getElementById("adminAudioElement");
    syncAdminLyricsHighlight(false);
    if (audioEl && !audioEl.paused && !audioEl.ended) {
      playerSyncFrameId = requestAnimationFrame(step);
    } else {
      playerSyncFrameId = null;
    }
  };
  playerSyncFrameId = requestAnimationFrame(step);
}

function stopAdminSyncLoop() {
  if (playerSyncFrameId !== null) {
    cancelAnimationFrame(playerSyncFrameId);
    playerSyncFrameId = null;
  }
}

function updatePlayerDrawerVisibility() {
  const drawer = document.getElementById("adminPlayerLyricsDrawer");
  const btn = document.getElementById("adminPlayerLyricsToggleBtn");
  if (!drawer || !btn) return;
  drawer.classList.toggle("open", state.player.drawerOpen);
  btn.textContent = state.player.drawerOpen ? "Ẩn lời" : "Lời bài hát";
}

function renderPlayerMetadataAndLyrics() {
  document.getElementById("adminPlayerTitle").textContent = state.player.title || "Untitled";
  const prefix = state.player.mode === "form" ? "[Form Preview] " : "";
  document.getElementById("adminPlayerSub").textContent = `${prefix}${state.player.artist || "Unknown Artist"}`;

  const coverEl = document.getElementById("adminPlayerCover");
  coverEl.onerror = () => { coverEl.src = ADMIN_DEFAULT_COVER; };
  coverEl.src = state.player.coverUrl || ADMIN_DEFAULT_COVER;

  state.player.parsedLyrics = parseAdminLyrics(state.player.lyrics);
  const badge = document.getElementById("adminPlayerSyncBadge");
  if (badge) {
    if (!state.player.parsedLyrics.lines.length) {
      badge.textContent = "No Lyrics";
    } else {
      badge.textContent = state.player.parsedLyrics.isSynced
        ? `Synced LRC (${state.player.parsedLyrics.lines.length} dòng)`
        : `Plain Text (${state.player.parsedLyrics.lines.length} dòng)`;
    }
  }
  renderLyricsLinesInto(
    document.getElementById("adminPlayerLyricsList"),
    state.player.parsedLyrics,
    "Bài hát này chưa có lời (lyrics)."
  );
  syncAdminLyricsHighlight(true);
}

function loadTrackIntoAdminPlayer(track, { autoPlay = true, openDrawer = true } = {}) {
  const audioUrl = String(track.audioUrl || "").trim();
  if (!/^https?:\/\//i.test(audioUrl)) {
    showToast("Audio URL không hợp lệ (phải bắt đầu bằng http:// hoặc https://).", "error");
    return;
  }

  const bar = document.getElementById("adminPlayerBar");
  const audioEl = document.getElementById("adminAudioElement");
  bar.classList.add("open");
  document.body.classList.add("player-open");

  const isSameUrl = state.player.audioUrl === audioUrl;
  state.player.mode = track.mode;
  state.player.songId = track.songId || null;
  state.player.title = track.title || "Untitled";
  state.player.artist = track.artist || "Unknown Artist";
  state.player.coverUrl = track.coverUrl || "";
  state.player.audioUrl = audioUrl;
  state.player.lyrics = track.lyrics || "";
  state.player.activeLineIndex = -1;
  state.player.drawerOpen = openDrawer;

  setStatus("adminPlayerStatus", "");
  updatePlayerDrawerVisibility();
  renderPlayerMetadataAndLyrics();

  if (!isSameUrl || !audioEl.src) {
    state.player.detectedDurationSec = 0;
    document.getElementById("applyAudioDurationBtn").style.display = "none";
    audioEl.src = audioUrl;
    audioEl.load();
  }

  if (autoPlay) {
    audioEl.play().catch((err) => {
      setStatus("adminPlayerStatus", "Trình duyệt chặn tự phát hoặc lỗi URL audio: " + err.message, true);
    });
  }
  renderSongsTable();
}

window.playCatalogSongInAdmin = (songId) => {
  const s = state.songs.find((x) => x.id === songId);
  if (!s) return;
  const audioEl = document.getElementById("adminAudioElement");
  if (state.player.mode === "catalog" && state.player.songId === s.id && audioEl && audioEl.src) {
    if (audioEl.paused) {
      audioEl.play().catch((err) => setStatus("adminPlayerStatus", "Playback error: " + err.message, true));
    } else {
      audioEl.pause();
    }
    return;
  }
  const artistInfo = resolveSongArtistInfo(s);
  loadTrackIntoAdminPlayer({
    mode: "catalog",
    songId: s.id,
    title: s.title || s.id,
    artist: artistInfo.artists.length ? artistInfo.artists.join(", ") : (s.artist || "Unknown Artist"),
    coverUrl: s.coverUrl || "",
    audioUrl: s.audioUrl || "",
    lyrics: s.lyrics || ""
  });
};

window.previewSongFormAudio = () => {
  const audioUrl = document.getElementById("songAudioUrl")?.value.trim() || "";
  const title = document.getElementById("songTitle")?.value.trim() || "Song Draft";
  const coverUrl = document.getElementById("songCoverUrl")?.value.trim() || "";
  const lyrics = document.getElementById("songLyrics")?.value || "";
  const artistNames = state.songArtistIds
    .map((id) => state.artists.find((a) => a.id === id)?.name)
    .filter(Boolean);

  loadTrackIntoAdminPlayer({
    mode: "form",
    songId: state.editing.songId || "draft",
    title,
    artist: artistNames.join(", ") || "Draft Artist",
    coverUrl,
    audioUrl,
    lyrics
  });
};

window.onSongLyricsInput = () => {
  const lyrics = document.getElementById("songLyrics")?.value || "";
  const parsed = parseAdminLyrics(lyrics);
  renderLyricsLinesInto(
    document.getElementById("formLyricsPreviewList"),
    parsed,
    "Nhập lời LRC bên trái và bấm Nghe thử (hoặc ▶ Play từ bảng bên dưới) để kiểm tra khớp lời theo thời gian thực."
  );
  if (state.player.mode === "form") {
    state.player.lyrics = lyrics;
    renderPlayerMetadataAndLyrics();
  } else {
    syncAdminLyricsHighlight(false);
  }
};

window.insertPlayerTimestampToLyrics = () => {
  const textarea = document.getElementById("songLyrics");
  const audioEl = document.getElementById("adminAudioElement");
  if (!textarea) return;
  const tag = formatLrcTimestamp(audioEl ? audioEl.currentTime : 0);
  const start = textarea.selectionStart ?? textarea.value.length;
  const end = textarea.selectionEnd ?? start;
  const before = textarea.value.slice(0, start);
  const after = textarea.value.slice(end);
  const prefixNewline = before.length > 0 && !before.endsWith("\n") && start === textarea.value.length ? "\n" : "";
  const inserted = `${prefixNewline}${tag}`;
  textarea.value = before + inserted + after;
  const nextCaret = before.length + inserted.length;
  textarea.focus();
  textarea.setSelectionRange(nextCaret, nextCaret);
  window.onSongLyricsInput();
};

window.applyAudioDurationToForm = () => {
  if (state.player.detectedDurationSec > 0) {
    document.getElementById("songDuration").value = String(state.player.detectedDurationSec);
    showToast(`Đã cập nhật Duration = ${state.player.detectedDurationSec}s từ file audio.`);
  }
};

window.toggleAdminLyricsDrawer = () => {
  state.player.drawerOpen = !state.player.drawerOpen;
  updatePlayerDrawerVisibility();
  if (state.player.drawerOpen) {
    syncAdminLyricsHighlight(true);
  }
};

window.setAdminPlaybackRate = (rate) => {
  const audioEl = document.getElementById("adminAudioElement");
  const numeric = parseFloat(rate);
  if (audioEl && Number.isFinite(numeric) && numeric > 0) {
    audioEl.playbackRate = numeric;
  }
};

window.closeAdminPlayer = () => {
  const audioEl = document.getElementById("adminAudioElement");
  if (audioEl) {
    audioEl.pause();
    audioEl.removeAttribute("src");
    audioEl.load();
  }
  stopAdminSyncLoop();
  state.player.mode = null;
  state.player.songId = null;
  state.player.audioUrl = "";
  state.player.activeLineIndex = -1;
  document.getElementById("adminPlayerBar")?.classList.remove("open");
  document.body.classList.remove("player-open");
  renderSongsTable();
};

(function initAdminAudioListeners() {
  const audioEl = document.getElementById("adminAudioElement");
  if (!audioEl) return;

  audioEl.addEventListener("play", () => {
    startAdminSyncLoop();
    renderSongsTable();
  });
  audioEl.addEventListener("pause", () => {
    stopAdminSyncLoop();
    syncAdminLyricsHighlight(false);
    renderSongsTable();
  });
  audioEl.addEventListener("ended", () => {
    stopAdminSyncLoop();
    syncAdminLyricsHighlight(false);
    renderSongsTable();
  });
  audioEl.addEventListener("seeked", () => syncAdminLyricsHighlight(true));
  audioEl.addEventListener("timeupdate", () => syncAdminLyricsHighlight(false));
  audioEl.addEventListener("loadedmetadata", () => {
    if (Number.isFinite(audioEl.duration) && audioEl.duration > 0) {
      const secs = Math.max(1, Math.round(audioEl.duration));
      state.player.detectedDurationSec = secs;
      const btn = document.getElementById("applyAudioDurationBtn");
      if (btn) {
        btn.textContent = `Dùng duration (${secs}s)`;
        btn.style.display = "inline-block";
      }
    }
  });
  audioEl.addEventListener("error", () => {
    stopAdminSyncLoop();
    setStatus("adminPlayerStatus", "Không tải được audio từ URL này (kiểm tra link Cloudinary hoặc định dạng âm thanh).", true);
    renderSongsTable();
  });

  window.onSongLyricsInput();
})();
