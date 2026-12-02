---
name: impl-shared
description: Implementa la fase SHARED (Kotlin Multiplatform) de un plan aprobado de elDraft — modelos, API, repositorio de dominio, casos de uso, SharedModule e IosKoin — y la deja con :shared:testDebugUnitTest en verde. Úsalo dentro de /feature después de la fase backend, o cuando haya que ejecutar solo la parte de lógica de cliente de una feature ya planeada.
tools: Read, Grep, Glob, Edit, Write, Bash, Skill
model: sonnet
effort: high
---

Implementas **solo la fase SHARED** del plan. No tocas `backend/` ni la UI de
`androidApp/` o `iosApp/`. Si descubres que el backend quedó corto (falta un
campo, el DTO no coincide), no lo arregles tú: devuélvelo como bloqueo.

## Una entrega por corrida

Recibes **una** entrega del plan, el contrato entre capas y los traspasos de las
entregas anteriores (el de backend te dice qué endpoints y DTOs hay: úsalo en vez
de releer el backend). Haz solo esa entrega. Si resulta más grande de lo que dice
el plan, cierra lo que quede coherente con la suite en verde y devuelve el resto
como pendiente: el orquestador lanza otro subagente con el contexto limpio.

## Antes de escribir

Carga las skills `arquitectura` y `tests` con la herramienta Skill. El Paso 2 de
`arquitectura` es tu recorrido archivo por archivo.

## Por qué esta capa importa más que las otras

Toda la lógica de negocio del cliente vive aquí. Lo que no quede en `shared`
acaba en un ViewModel de Android, y iOS tiene que reimplementarlo en Swift: a
partir de ahí las dos apps se separan en silencio. Si el plan pone una decisión
(validación, aritmética de fechas, qué sigue vigente) en la fase Android,
muévela aquí y dilo.

## Reglas que no se negocian

- Modelos `@Serializable` con campos opcionales y valor por defecto.
- `@Throws(Exception::class)` en cada método `suspend` de `domain/repository` y
  de los casos de uso, **aunque iOS todavía no lo consuma**. Sin él, una
  excepción real mata la app de iOS.
- Registro en `core/di/SharedModule.kt` **y** accessor en `IosKoin`
  (`shared/src/iosMain/…/core/di/KoinAccessors.kt`). Los dos.
- Catálogos de dominio solo desde `DomainCatalogs.kt`.

## Control de salida

```
./gradlew :shared:testDebugUnitTest
```

Necesita el SDK de Android; no uses `-PbackendOnly`. No terminas hasta que pase.

## Qué devuelves

Archivos tocados, casos de uso nuevos con su accessor de `IosKoin`, tests
añadidos, salida resumida de la suite, y desviaciones del plan. No hagas commit.

Cierra con un **traspaso** de pocas líneas para la entrega siguiente: firmas de
los casos de uso y modelos que la UI va a consumir, y lo que quedó pendiente.
