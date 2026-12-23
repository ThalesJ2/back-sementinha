--liquibase formatted sql

--changeset sementinha:004-origens
-- O canal e gravado pronto (regra em Attribution.java) para o relatorio so agrupar.
alter table site_sessions
    add column utm_content varchar(255),
    add column utm_term    varchar(255),
    add column channel     varchar(30);
alter table orders
    add column utm_content varchar(255),
    add column utm_term    varchar(255),
    add column channel     varchar(30);

update site_sessions set channel = case
    when utm_source = 'direto' then 'DIRETO'
    when utm_source in ('tiktok', 'instagram', 'facebook', 'youtube', 'pinterest', 'kwai') then 'REDE_SOCIAL_ORGANICA'
    when utm_source in ('google', 'bing') then 'BUSCA_ORGANICA'
    when utm_source = 'whatsapp' then 'MENSAGEM'
    when utm_medium is null and utm_source like '%.%' then 'INDICACAO'
    else 'OUTROS' end;
update orders set channel = case
    when utm_source = 'direto' then 'DIRETO'
    when utm_source in ('tiktok', 'instagram', 'facebook', 'youtube', 'pinterest', 'kwai') then 'REDE_SOCIAL_ORGANICA'
    when utm_source in ('google', 'bing') then 'BUSCA_ORGANICA'
    when utm_source = 'whatsapp' then 'MENSAGEM'
    when utm_medium is null and utm_source like '%.%' then 'INDICACAO'
    else 'OUTROS' end;

alter table site_sessions alter column channel set not null;
alter table orders alter column channel set not null;
