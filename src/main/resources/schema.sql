CREATE TABLE IF NOT EXISTS members (
 id varchar(64) primary key, name varchar(100) not null, email varchar(200) unique,
 secret varchar(255), bio text default '', contact varchar(160) default '', consent boolean default false
);
CREATE TABLE IF NOT EXISTS projects (
 id varchar(64) primary key, owner varchar(64) references members, published text,
 draft text, state varchar(20), reason text default '', updated bigint, published_at bigint, revision int default 0
);
CREATE TABLE IF NOT EXISTS favorites (
 uid varchar(64) references members, pid varchar(64) references projects, primary key(uid,pid)
);
CREATE TABLE IF NOT EXISTS views_log (
 uid varchar(64) references members, pid varchar(64) references projects, ts bigint
);
CREATE TABLE IF NOT EXISTS searches (
 id varchar(64) primary key, uid varchar(64) references members, title varchar(100), filters text
);
CREATE TABLE IF NOT EXISTS alerts (
 search_id varchar(64) references searches on delete cascade, pid varchar(64) references projects,
 ts bigint, seen boolean default false, primary key(search_id,pid)
);
CREATE TABLE IF NOT EXISTS orders (
 id varchar(64) primary key, uid varchar(64) references members, state varchar(30), ts bigint, paid_at bigint
);
CREATE TABLE IF NOT EXISTS events (
 uid varchar(64) references members, pid varchar(64) references projects, kind varchar(40), ts bigint, note text
);
CREATE INDEX IF NOT EXISTS idx_views ON views_log(uid, ts);
CREATE INDEX IF NOT EXISTS idx_orders ON orders(uid, state);
CREATE INDEX IF NOT EXISTS idx_projects ON projects(published_at);
CREATE TABLE IF NOT EXISTS buyer_documents (
 id varchar(36) primary key, uid varchar(64) not null references members,
 pid varchar(64) not null references projects, published_at bigint not null,
 title varchar(100) not null, price bigint not null, created bigint not null,
 pdf text not null, unique(uid,pid,published_at)
);
