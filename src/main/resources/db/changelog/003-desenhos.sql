--liquibase formatted sql

--changeset sementinha:003-desenhos
create table drawings (
    id              uuid primary key,
    slug            varchar(50)  not null unique,
    title           varchar(100) not null,
    bible_reference varchar(120) not null,
    theme           varchar(60)  not null,
    scene           varchar(500) not null,
    invitation      varchar(300) not null,
    question        varchar(300) not null,
    lesson_value    varchar(120) not null,
    lesson          varchar(500) not null,
    free            boolean      not null,
    status          varchar(20)  not null check (status in ('ATIVO', 'INATIVO')),
    -- Aumenta quando o mapa das areas muda: a pintura salva da versao antiga nao serve na nova.
    version         integer      not null check (version >= 1),
    sort_order      integer      not null default 0,
    created_at      timestamptz  not null,
    updated_at      timestamptz  not null
);

-- A arte fica no banco: entra no backup, sobrevive a cada publicacao e nao tem endereco publico.
create table drawing_files (
    drawing_id uuid        not null references drawings (id) on delete cascade,
    name       varchar(20) not null check (name in ('capa.webp', 'linhas.webp', 'mapa.bin', 'mapa.raw', 'areas.json')),
    content    bytea       not null,
    size_bytes integer     not null,
    sha256     varchar(64) not null,
    primary key (drawing_id, name)
);

-- Arquivos pagos baixados por conta e por dia: freia quem tenta copiar tudo ou repassar a conta.
create table drawing_downloads (
    customer_id uuid    not null references customers (id) on delete cascade,
    day         date    not null,
    files       integer not null,
    primary key (customer_id, day)
);
