/* Navigasi bersama untuk semua halaman dokumentasi.
   Untuk menambah halaman: tambahkan satu baris di PAGES, lalu buat file HTML-nya
   dengan <body data-page="nama-file-tanpa-.html">. */

const PAGES = [
  { group: "Mulai", file: "index.html", title: "Beranda", icon: "house" },
  { group: "Mulai", file: "menjalankan.html", title: "Cara Menjalankan", icon: "play-circle" },
  { group: "Cara Kerja AI", file: "model.html", title: "Model AI", icon: "cpu" },
  { group: "Cara Kerja AI", file: "perhitungan-ai.html", title: "Perhitungan AI", icon: "calculator" },
  { group: "Cara Kerja AI", file: "alur.html", title: "Alur Aplikasi ke AI", icon: "diagram-3" },
];

function currentIndex() {
  const page = document.body.dataset.page || "index";
  return Math.max(0, PAGES.findIndex((p) => p.file === `${page}.html`));
}

function navLinks(activeIndex) {
  let html = "";
  let group = null;
  PAGES.forEach((p, i) => {
    if (p.group !== group) {
      group = p.group;
      html += `<div class="pp-nav-group">${group}</div>`;
    }
    const active = i === activeIndex ? " active" : "";
    const aria = i === activeIndex ? ' aria-current="page"' : "";
    html += `<a class="pp-nav-link${active}" href="${p.file}"${aria}><i class="bi bi-${p.icon}"></i>${p.title}</a>`;
  });
  return html;
}

function renderTopbar(activeIndex) {
  const el = document.getElementById("topbar");
  if (!el) return;
  el.innerHTML = `
    <nav class="navbar pp-topbar sticky-top">
      <div class="container-xxl">
        <a class="pp-brand font-hud d-flex align-items-center gap-2" href="index.html">
          <i class="bi bi-crosshair fs-4"></i> PERISAI PILOT <span class="badge text-bg-secondary fw-normal">DOCS</span>
        </a>
        <button class="btn btn-outline-info btn-sm d-lg-none" type="button" data-bs-toggle="offcanvas" data-bs-target="#ppMenu" aria-controls="ppMenu">
          <i class="bi bi-list"></i> Menu
        </button>
        <span class="d-none d-lg-inline small text-secondary">Prototipe AI follow-me untuk drone DJI</span>
      </div>
    </nav>
    <div class="offcanvas offcanvas-start text-bg-dark" tabindex="-1" id="ppMenu" aria-labelledby="ppMenuLabel">
      <div class="offcanvas-header">
        <h5 class="offcanvas-title font-hud" id="ppMenuLabel">Daftar Isi</h5>
        <button type="button" class="btn-close btn-close-white" data-bs-dismiss="offcanvas" aria-label="Tutup"></button>
      </div>
      <div class="offcanvas-body pt-0">${navLinks(activeIndex)}</div>
    </div>`;
}

function renderSidebar(activeIndex) {
  const el = document.getElementById("sidebar");
  if (el) el.innerHTML = `<nav class="pp-sidebar py-3" aria-label="Daftar isi">${navLinks(activeIndex)}</nav>`;
}

function slug(text) {
  return text
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, "-")
    .replace(/(^-|-$)/g, "");
}

function renderToc() {
  const el = document.getElementById("toc");
  const headings = [...document.querySelectorAll("main h2")];
  headings.forEach((h) => {
    if (!h.id) h.id = slug(h.textContent);
  });
  if (!el || headings.length < 2) return;
  el.innerHTML =
    `<div class="pp-toc py-3"><div class="pp-nav-group ms-0">Di halaman ini</div>` +
    headings.map((h) => `<a href="#${h.id}">${h.textContent}</a>`).join("") +
    `</div>`;
}

function renderPager(activeIndex) {
  const el = document.getElementById("pager");
  if (!el) return;
  const prev = PAGES[activeIndex - 1];
  const next = PAGES[activeIndex + 1];
  el.innerHTML = `
    <div class="row g-3 pp-pager mt-5">
      <div class="col-6">${prev ? `<a href="${prev.file}"><small><i class="bi bi-arrow-left"></i> Sebelumnya</small><div>${prev.title}</div></a>` : ""}</div>
      <div class="col-6 text-end">${next ? `<a href="${next.file}"><small>Berikutnya <i class="bi bi-arrow-right"></i></small><div>${next.title}</div></a>` : ""}</div>
    </div>
    <footer class="pp-footer mt-5 py-4">
      Dokumentasi PERISAI PILOT · prototipe · isi mengikuti kode di proyek <code>AI DRONE CONTROL</code>.
    </footer>`;
}

function addCopyButtons() {
  document.querySelectorAll("pre").forEach((pre) => {
    const button = document.createElement("button");
    button.type = "button";
    button.className = "btn btn-outline-info pp-copy";
    button.textContent = "Salin";
    button.addEventListener("click", async () => {
      const text = pre.querySelector("code")?.innerText ?? pre.innerText;
      try {
        await navigator.clipboard.writeText(text.trim());
        button.textContent = "Tersalin";
      } catch {
        button.textContent = "Gagal";
      }
      setTimeout(() => (button.textContent = "Salin"), 1500);
    });
    pre.appendChild(button);
  });
}

document.addEventListener("DOMContentLoaded", () => {
  const index = currentIndex();
  renderTopbar(index);
  renderSidebar(index);
  renderToc();
  renderPager(index);
  addCopyButtons();
});
