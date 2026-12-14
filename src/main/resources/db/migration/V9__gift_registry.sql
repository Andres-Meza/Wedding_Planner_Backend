-- V9: mesa de regalos.
--
-- Decisiones de modelado:
--   * gift guarda el catálogo: categoría, nombre y cantidad total. Las
--     unidades disponibles NO se guardan: se calculan como
--     total_quantity - (selecciones del regalo), así nunca se desincronizan.
--   * gift_selection es la elección de una invitación (persona o familia).
--     invitation_id es UNIQUE: una invitación tiene un solo regalo a la vez;
--     cambiar de regalo actualiza su fila.
--   * Concurrencia: el servicio bloquea la fila del regalo (SELECT ... FOR
--     UPDATE) antes de contar sus selecciones e insertar, de modo que dos
--     invitaciones no pueden llevarse la última unidad a la vez.
--   * Borrar una invitación borra su selección (libera el regalo). Un regalo
--     ya elegido no se puede borrar (ON DELETE RESTRICT).
--
-- Migración solo aditiva: no toca tablas existentes.

CREATE TABLE gift
(
  id             BIGSERIAL PRIMARY KEY,
  category       VARCHAR(100) NOT NULL,
  name           VARCHAR(150) NOT NULL,
  total_quantity INTEGER      NOT NULL CHECK (total_quantity BETWEEN 1 AND 1000),
  created_at     TIMESTAMP    NOT NULL DEFAULT now(),
  updated_at     TIMESTAMP    NOT NULL DEFAULT now()
);

-- Un mismo producto no se repite dentro de su categoría (sin importar
-- mayúsculas). También sirve para encontrar el regalo al importar.
CREATE UNIQUE INDEX uq_gift_category_name
  ON gift (lower(category), lower(name));

CREATE TABLE gift_selection
(
  id            BIGSERIAL PRIMARY KEY,
  invitation_id BIGINT    NOT NULL UNIQUE REFERENCES invitation (id) ON DELETE CASCADE,
  gift_id       BIGINT    NOT NULL REFERENCES gift (id) ON DELETE RESTRICT,
  selected_at   TIMESTAMP NOT NULL DEFAULT now()
);

-- Conteo de unidades elegidas por regalo.
CREATE INDEX idx_gift_selection_gift_id
  ON gift_selection (gift_id);
