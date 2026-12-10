(() => {
  const root = document.documentElement;
  const themeButton = document.getElementById("theme-toggle");
  const search = document.getElementById("guide-search");
  const searchHint = document.getElementById("search-hint");
  const sections = [...document.querySelectorAll(".guide-section")];
  const navLinks = [...document.querySelectorAll(".side-nav a")];
  const allDetails = [...document.querySelectorAll("details")];
  const initialOpen = new Map(allDetails.map(detail => [detail, detail.open]));
  const openedBySearch = new Set();

  const storedTheme = localStorage.getItem("hesabudeskpro-help-theme");
  if (storedTheme === "dark") root.dataset.theme = "dark";
  themeButton.textContent = root.dataset.theme === "dark" ? "Light mode" : "Dark mode";
  themeButton.addEventListener("click", () => {
    const dark = root.dataset.theme !== "dark";
    if (dark) root.dataset.theme = "dark";
    else delete root.dataset.theme;
    localStorage.setItem("hesabudeskpro-help-theme", dark ? "dark" : "light");
    themeButton.textContent = dark ? "Light mode" : "Dark mode";
  });

  function restoreSearchDetails() {
    for (const detail of openedBySearch) detail.open = initialOpen.get(detail) ?? false;
    openedBySearch.clear();
  }

  function applySearch() {
    const raw = search.value.trim();
    const query = raw.toLocaleLowerCase();

    if (query === "") {
      restoreSearchDetails();
      searchHint.textContent = "";
      searchHint.classList.remove("no-results");
      for (const section of sections) section.classList.remove("search-hidden");
      return;
    }

    let matches = 0;
    for (const section of sections) {
      const hit = section.textContent.toLocaleLowerCase().includes(query);
      section.classList.toggle("search-hidden", !hit);
      if (!hit) continue;

      matches++;
      for (const detail of section.querySelectorAll("details")) {
        if (!detail.open && detail.textContent.toLocaleLowerCase().includes(query)) {
          detail.open = true;
          openedBySearch.add(detail);
        }
      }
    }

    searchHint.classList.toggle("no-results", matches === 0);
    searchHint.textContent = matches === 0
      ? `No chapters match “${raw}”. Try a shorter word such as receipt, backup, printer or invoice.`
      : `${matches} chapter${matches === 1 ? "" : "s"} match “${raw}”.`;
  }

  search.addEventListener("input", applySearch);

  document.addEventListener("keydown", event => {
    if ((event.ctrlKey || event.metaKey) && event.key.toLocaleLowerCase() === "k") {
      event.preventDefault();
      search.focus();
      search.select();
    }
    if (event.key === "Escape" && document.activeElement === search) {
      search.value = "";
      applySearch();
      search.blur();
    }
  });

  // Printing should include every playbook, even ones the reader left closed.
  let printState = null;
  window.addEventListener("beforeprint", () => {
    printState = [...document.querySelectorAll("details")].map(detail => [detail, detail.open]);
    document.querySelectorAll("details").forEach(detail => { detail.open = true; });
  });
  window.addEventListener("afterprint", () => {
    if (!printState) return;
    for (const [detail, open] of printState) detail.open = open;
    printState = null;
  });

  const observer = new IntersectionObserver(entries => {
    const visible = entries.filter(entry => entry.isIntersecting).sort((a, b) => b.intersectionRatio - a.intersectionRatio)[0];
    if (!visible) return;
    for (const link of navLinks) {
      link.classList.toggle("active", link.hash === `#${visible.target.id}`);
    }
  }, { rootMargin: "-15% 0px -70% 0px", threshold: [0, 0.2, 0.5] });
  sections.forEach(section => observer.observe(section));
})();
