--liquibase formatted sql

--changeset sementinha:002-clientes
create table customers (
    id            uuid primary key,
    -- O "sub" do Google: nunca muda, mesmo se a pessoa trocar o e-mail.
    google_sub    varchar(300) not null unique,
    email         varchar(180) not null,
    -- true so quando o Google garante o dono do e-mail (Gmail ou Workspace).
    email_trusted boolean      not null,
    name          varchar(120) not null,
    token_version integer      not null default 0,
    last_login_at timestamptz  not null,
    created_at    timestamptz  not null
);

--changeset sementinha:002-cupons
create table coupons (
    id                uuid primary key,
    -- Sempre em maiusculas.
    code              varchar(40) not null unique,
    discount_type     varchar(20) not null check (discount_type in ('PERCENTUAL', 'VALOR')),
    -- Porcentagem inteira ou centavos, conforme o tipo.
    discount_value    bigint      not null check (discount_value >= 1),
    -- No Pix Automatico: so a primeira cobranca ou todas.
    applies_to        varchar(20) not null check (applies_to in ('PRIMEIRA_COBRANCA', 'TODAS_COBRANCAS')),
    starts_on         date,
    ends_on           date,
    max_uses          integer check (max_uses >= 1),
    once_per_customer boolean     not null,
    status            varchar(20) not null check (status in ('ATIVO', 'INATIVO')),
    created_at        timestamptz not null,
    updated_at        timestamptz not null,
    constraint ck_coupons_percent check (discount_type <> 'PERCENTUAL' or discount_value <= 99),
    constraint ck_coupons_period check (ends_on >= starts_on)
);

-- Sem nenhuma linha, o cupom vale para todos os produtos.
create table coupon_products (
    coupon_id  uuid not null references coupons (id) on delete cascade,
    product_id uuid not null references products (id),
    primary key (coupon_id, product_id)
);

--changeset sementinha:002-forma-de-pagamento
-- Plano que tambem pode ser pago com um Pix so, por um periodo, sem renovar.
alter table products add column accepts_single_pix boolean not null default false;
alter table products add constraint ck_products_single_pix check (billing_type = 'ASSINATURA' or not accepts_single_pix);

alter table orders add column payment_method varchar(20);
alter table orders add column list_price_cents bigint;
alter table orders add column discount_cents bigint not null default 0;
alter table orders add column renewal_cents bigint;
alter table orders add column coupon_id uuid references coupons (id);
alter table orders add column coupon_code varchar(40);
alter table orders add column customer_id uuid references customers (id);
alter table orders add column access_until timestamptz;
update orders set list_price_cents = amount_cents,
    payment_method = case billing_type when 'ASSINATURA' then 'PIX_AUTOMATICO' else 'PIX' end,
    renewal_cents = case billing_type when 'ASSINATURA' then amount_cents end;
alter table orders alter column payment_method set not null;
alter table orders alter column list_price_cents set not null;
alter table orders add constraint ck_orders_payment_method check (payment_method in ('PIX', 'PIX_AUTOMATICO'));
alter table orders add constraint ck_orders_price check (discount_cents >= 0 and amount_cents = list_price_cents - discount_cents);
alter table orders add constraint ck_orders_renewal check ((payment_method = 'PIX_AUTOMATICO') = (renewal_cents is not null));
create index ix_orders_coupon on orders (coupon_id) where coupon_id is not null;
create index ix_orders_customer on orders (customer_id) where customer_id is not null;

-- false = falta avisar a Woovi que, depois do desconto da primeira, o valor volta ao normal.
alter table subscriptions add column value_synced boolean not null default true;

--changeset sementinha:002-planos-escondidos
-- Precos de exemplo. Nascem escondidos: so vendem depois que um admin conferir o preco e por a venda.
insert into products (id, slug, name, description, billing_type, frequency, price_cents, access_key, status, sort_order, accepts_single_pix, created_at, updated_at)
values
  (gen_random_uuid(), 'sementinha-mensal', 'Sementinha Mensal', 'Todas as histórias enquanto o plano estiver em dia.', 'ASSINATURA', 'MENSAL', 990, 'completa', 'INATIVO', 10, true, now(), now()),
  (gen_random_uuid(), 'sementinha-trimestral', 'Sementinha Trimestral', 'Todas as histórias por 3 meses.', 'ASSINATURA', 'TRIMESTRAL', 2490, 'completa', 'INATIVO', 11, true, now(), now()),
  (gen_random_uuid(), 'sementinha-semestral', 'Sementinha Semestral', 'Todas as histórias por 6 meses.', 'ASSINATURA', 'SEMESTRAL', 4490, 'completa', 'INATIVO', 12, true, now(), now()),
  (gen_random_uuid(), 'sementinha-anual', 'Sementinha Anual', 'Todas as histórias por 1 ano.', 'ASSINATURA', 'ANUAL', 7990, 'completa', 'INATIVO', 13, true, now(), now())
on conflict (slug) do nothing;

--changeset sementinha:002-cupom-exemplo
insert into coupons (id, code, discount_type, discount_value, applies_to, once_per_customer, status, created_at, updated_at)
values (gen_random_uuid(), 'BEMVINDO10', 'PERCENTUAL', 10, 'PRIMEIRA_COBRANCA', true, 'INATIVO', now(), now())
on conflict (code) do nothing;
