(() => {
  const root = document.documentElement;
  const themeButton = document.getElementById("theme-toggle");
  const search = document.getElementById("guide-search");
  const sections = [...document.querySelectorAll(".guide-section")];
  const navLinks = [...document.querySelectorAll(".side-nav a")];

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

  search.addEventListener("input", () => {
    const query = search.value.trim().toLocaleLowerCase();
    for (const section of sections) {
      section.classList.toggle("search-hidden", query !== "" && !section.textContent.toLocaleLowerCase().includes(query));
    }
  });

  document.addEventListener("keydown", event => {
    if ((event.ctrlKey || event.metaKey) && event.key.toLocaleLowerCase() === "k") {
      event.preventDefault();
      search.focus();
    }
    if (event.key === "Escape" && document.activeElement === search) {
      search.value = "";
      search.dispatchEvent(new Event("input"));
      search.blur();
    }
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
