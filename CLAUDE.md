# elDraft

El proyecto vive en `elDraft-app/`; la raíz solo guarda documentos de producto y
`.github/`.

Las sesiones de trabajo se abren **dentro de `elDraft-app/`**
(`cd elDraft-app && claude`). Solo desde ahí se cargan los subagentes de la
factory (`planificador`, `impl-*`, `revisor`…) con su modelo y sus herramientas,
los comandos `/feature`, `/paridad` y `/mantenimiento`, y
`elDraft-app/.claude/settings.json`: el hook que revisa los design tokens al
editar y las reglas que impiden leer secretos o hacer `git push`.

Si una sesión interactiva arrancó en la raíz y le piden trabajo de la factory,
lo avisa en una línea antes de empezar. Las corridas de GitHub traen su propio
contexto (`elDraft-app/scripts/factory/prompts/`); esto no aplica a ellas.
