(() => {
  "use strict";

  // --- Hero screenshot rotator (progressive enhancement; first image works without JS) ----
  const frames = [
    { src: "assets/hero-conversation.png", label: "conversation", alt: "Conversation screen in dark mode", bg: "#0d1117" },
    { src: "assets/hero-photo.png", label: "photo", alt: "A photo sent to the agent, shown as a bubble with a caption", bg: "#0d1117" },
    { src: "assets/hero-reactions.png", label: "reactions", alt: "Long-press reaction bar on an agent reply", bg: "#0d1117" },
    { src: "assets/hero-ptt.png", label: "push-to-talk", alt: "Push-to-talk overlay listening for speech", bg: "#06080b" },
    { src: "assets/hero-settings.png", label: "settings", alt: "Settings screen with connection, notifications, voice and appearance cards", bg: "#0d1117" },
    { src: "assets/hero-diagnostics.png", label: "diagnostics", alt: "Diagnostics screen with app, voice and push wake cards", bg: "#0d1117" },
  ];
  const img = document.getElementById("rotator-img");
  const label = document.getElementById("rotator-label");
  const statusBand = document.querySelector(".phone-status");
  const reduceMotion = window.matchMedia("(prefers-reduced-motion: reduce)").matches;

  if (img && label) {
    // Preload so the crossfade never shows an empty frame.
    frames.forEach((f) => {
      const pre = new Image();
      pre.src = f.src;
    });
    img.src = frames[0].src;
    img.alt = frames[0].alt;
    label.textContent = frames[0].label;
    if (statusBand) statusBand.style.background = frames[0].bg;
    img.classList.add("active");

    if (!reduceMotion && frames.length > 1) {
      let index = 0;
      let paused = false;
      const advance = () => {
        if (paused) return;
        index = (index + 1) % frames.length;
        const next = frames[index];
        img.classList.remove("active");
        window.setTimeout(() => {
          img.src = next.src;
          img.alt = next.alt;
          label.textContent = next.label;
          if (statusBand) statusBand.style.background = next.bg;
          img.classList.add("active");
        }, 260);
      };
      window.setInterval(advance, 4200);
      document.addEventListener("visibilitychange", () => {
        paused = document.hidden;
      });
    }
  }

  // --- Latest release tag (unauthenticated GitHub API; silent fallback to "latest") -------
  fetch("https://api.github.com/repos/niels-emmer/nanoclaw-talk/releases/latest", {
    headers: { Accept: "application/vnd.github+json" },
  })
    .then((r) => (r.ok ? r.json() : null))
    .then((release) => {
      if (!release || typeof release.tag_name !== "string") return;
      const tag = release.tag_name;
      const version = document.getElementById("hero-version");
      if (version) version.textContent = tag;
      document.querySelectorAll(".release-tag").forEach((el) => {
        el.textContent = tag;
      });
    })
    .catch(() => {
      /* Offline or rate-limited: the static "latest"/"APK" labels stay. */
    });
})();
