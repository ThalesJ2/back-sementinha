--liquibase formatted sql

--changeset sementinha:005-arquivo-do-produto
-- O ZIP que a compra entrega. Fica no banco pelo mesmo motivo dos desenhos: entra no backup,
-- sobrevive a cada publicacao e nao tem endereco publico.
create table product_files (
    id         uuid         primary key,
    product_id uuid         not null unique references products (id) on delete cascade,
    name       varchar(120) not null,
    size_bytes bigint       not null,
    updated_at timestamptz  not null
);

-- Em partes de 1 MB: o servidor nunca carrega o arquivo inteiro na memoria.
create table product_file_parts (
    file_id uuid    not null references product_files (id) on delete cascade,
    part    integer not null,
    content bytea   not null,
    primary key (file_id, part)
);
-- ZIP ja vem comprimido.
alter table product_file_parts alter column content set storage external;

-- Quantas vezes cada compra baixou por dia: freia link repassado e ajuda no atendimento.
create table order_downloads (
    order_id  uuid        not null references orders (id) on delete cascade,
    day       date        not null,
    downloads integer     not null,
    last_at   timestamptz not null,
    primary key (order_id, day)
);
