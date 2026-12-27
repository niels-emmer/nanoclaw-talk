# Diagrams

Made with the `excalidraw-diagrams` skill: a declarative source spec, the generated
`.excalidraw` scene, and the rendered `.svg` that the README embeds.

| diagram | shows | source |
|---|---|---|
| [`how-it-works.svg`](how-it-works.svg) | Phone ↔ host channel ↔ ntfy: endpoints, agent group, opaque ping, deep link | [`src/how-it-works.diagram.json`](src/how-it-works.diagram.json) |

## Rebuild

```bash
node docs/diagrams/tools/spec-to-diagram.mjs docs/diagrams/src/how-it-works.diagram.json
node docs/diagrams/tools/validate.mjs docs/diagrams/how-it-works.excalidraw
node docs/diagrams/tools/describe.mjs docs/diagrams/how-it-works.excalidraw
npx -y @excalidraw/cli@1.4.0 check  docs/diagrams/how-it-works.excalidraw
npx -y @excalidraw/cli@1.4.0 render docs/diagrams/how-it-works.excalidraw --out docs/diagrams/how-it-works.svg
```

Generated files — the `.excalidraw` scene and the `.svg` render — are never hand-edited.
The scene carries `customData.excalidrawGenerators.source` on every element (that is
how it is proven generated; `validate.mjs` enforces it), and the `.svg` inlines the
fonts, so it is not meant to be read or patched as text. Change the spec, re-run the
commands above.

`tools/` holds vendored copies of the `excalidraw-diagrams` skill's scripts, including
the skill's generic `tools/README.md` (its example filenames are illustrative — the
commands above are this repo's canonical recipe). Re-copy the whole set after a skill
update; they are copies, not symlinks. Rendering with `npx @excalidraw/cli` is a
maintainer step, not something CI runs — nothing checks that the `.svg` still matches
the spec, so re-render in the same change as any spec edit.
