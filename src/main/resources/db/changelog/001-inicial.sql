--liquibase formatted sql

--changeset sementinha:001-tabelas
create table admins (
    id            uuid primary key,
    name          varchar(120) not null,
    email         varchar(180) not null,
    password_hash varchar(100) not null,
    active        boolean      not null default true,
    -- Sair ou trocar a senha aumenta o numero e derruba todos os tokens ja emitidos.
    token_version integer      not null default 0,
    last_login_at timestamptz,
    created_at    timestamptz  not null
);
create unique index ux_admins_email on admins (lower(email));

create table products (
    id               uuid primary key,
    slug             varchar(80)  not null unique,
    name             varchar(120) not null,
    description      varchar(2000),
    billing_type     varchar(20)  not null check (billing_type in ('AVULSO', 'ASSINATURA')),
    frequency        varchar(20) check (frequency in ('MENSAL', 'TRIMESTRAL', 'SEMESTRAL', 'ANUAL')),
    price_cents      bigint       not null check (price_cents >= 100),
    compare_at_cents bigint check (compare_at_cents > price_cents),
    -- O que a compra libera no aplicativo. Dois produtos podem liberar a mesma coisa.
    access_key       varchar(60)  not null,
    image_url        varchar(500),
    status           varchar(20)  not null check (status in ('ATIVO', 'INATIVO')),
    sort_order       integer      not null default 0,
    created_at       timestamptz  not null,
    updated_at       timestamptz  not null,
    constraint ck_products_frequency check ((billing_type = 'ASSINATURA') = (frequency is not null))
);

-- O pedido copia nome, preco e regras do produto: mudar o preco depois nao mexe no que ja foi vendido.
create table orders (
    id               uuid primary key,
    code             varchar(12)  not null unique,
    product_id       uuid         not null references products (id),
    product_slug     varchar(80)  not null,
    product_name     varchar(120) not null,
    billing_type     varchar(20)  not null check (billing_type in ('AVULSO', 'ASSINATURA')),
    frequency        varchar(20),
    access_key       varchar(60)  not null,
    amount_cents     bigint       not null check (amount_cents > 0),
    status           varchar(20)  not null check (status in ('PENDENTE', 'PAGO', 'EXPIRADO', 'CANCELADO', 'FALHOU')),
    buyer_name       varchar(120) not null,
    buyer_email      varchar(180) not null,
    buyer_cpf        varchar(11),
    buyer_phone      varchar(13),
    woovi_id         varchar(200),
    br_code          text,
    payment_link_url varchar(500),
    expires_at       timestamptz,
    paid_at          timestamptz,
    failure_reason   varchar(500),
    last_checked_at  timestamptz,
    idempotency_key  varchar(100) unique,
    visitor_id       uuid,
    utm_source       varchar(100) not null,
    utm_medium       varchar(100),
    utm_campaign     varchar(255),
    created_at       timestamptz  not null,
    updated_at       timestamptz  not null
);
create index ix_orders_created on orders (created_at desc);
create index ix_orders_pending on orders (created_at) where status = 'PENDENTE';
create index ix_orders_buyer on orders (lower(buyer_email));

create table subscriptions (
    id                 uuid primary key,
    order_id           uuid        not null unique references orders (id),
    status             varchar(30) not null
        check (status in ('AGUARDANDO_APROVACAO', 'ATIVA', 'INADIMPLENTE', 'CANCELADA')),
    woovi_id           varchar(200) unique,
    approved_at        timestamptz,
    current_period_end timestamptz,
    canceled_at        timestamptz,
    cancel_reason      varchar(200),
    last_checked_at    timestamptz,
    created_at         timestamptz not null,
    updated_at         timestamptz not null
);

-- Cada dinheiro que entrou: 1 linha na compra avulsa, 1 por parcela na assinatura. E a base do faturamento.
create table payments (
    id                 uuid primary key,
    order_id           uuid        not null references orders (id),
    installment_number integer     not null check (installment_number >= 1),
    amount_cents       bigint      not null check (amount_cents > 0),
    woovi_id           varchar(200),
    paid_at            timestamptz not null,
    created_at         timestamptz not null,
    constraint ux_payments_installment unique (order_id, installment_number)
);
create index ix_payments_paid on payments (paid_at);

create table webhook_events (
    id              uuid primary key,
    idempotency_key varchar(600) not null unique,
    event           varchar(100) not null,
    correlation_id  varchar(200),
    outcome         varchar(20)  not null check (outcome in ('PROCESSADO', 'IGNORADO', 'REJEITADO', 'FALHOU')),
    reason          varchar(500),
    payload         text         not null,
    received_at     timestamptz  not null
);
create index ix_webhook_events_received on webhook_events (received_at desc);

-- Visitas: so um numero aleatorio do navegador. Nada de IP, nome ou e-mail.
create table site_sessions (
    id            uuid primary key,
    visitor_id    uuid         not null,
    utm_source    varchar(100) not null,
    utm_medium    varchar(100),
    utm_campaign  varchar(255),
    referrer_host varchar(255),
    landing_path  varchar(255),
    device        varchar(20)  not null check (device in ('CELULAR', 'TABLET', 'COMPUTADOR')),
    started_at    timestamptz  not null,
    last_seen_at  timestamptz  not null
);
create index ix_site_sessions_visitor on site_sessions (visitor_id, last_seen_at desc);
create index ix_site_sessions_started on site_sessions (started_at);
create index ix_site_sessions_last_seen on site_sessions (last_seen_at);

create table site_events (
    id           bigint generated always as identity primary key,
    session_id   uuid        not null references site_sessions (id) on delete cascade,
    visitor_id   uuid        not null,
    type         varchar(30) not null check (type in ('PAGINA_VISTA', 'PRODUTO_VISTO', 'CHECKOUT_ABERTO')),
    path         varchar(255),
    product_slug varchar(80),
    created_at   timestamptz not null
);
create index ix_site_events_created on site_events (created_at, type);
create index ix_site_events_session on site_events (session_id);

--changeset sementinha:001-primeiro-produto
-- O produto que ja existe no aplicativo (AppSementinha-Desenho, src/loja.ts).
insert into products (id, slug, name, description, billing_type, price_cents, access_key, status, sort_order, created_at, updated_at)
values (gen_random_uuid(), 'sementinha-completa', 'Sementinha Completa',
        'Todas as histórias de hoje e as que chegarem, para sempre, sem anúncios e sem assinatura.',
        'AVULSO', 1990, 'completa', 'ATIVO', 1, now(), now());
