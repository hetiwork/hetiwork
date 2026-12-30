CREATE TABLE IF NOT EXISTS admin_user (
  id            VARCHAR(36) PRIMARY KEY,
  username      VARCHAR(64) NOT NULL UNIQUE,
  password_hash VARCHAR(255) NOT NULL,
  name          VARCHAR(64) NOT NULL,
  role          VARCHAR(32) NOT NULL DEFAULT 'admin',
  status        VARCHAR(16) NOT NULL DEFAULT 'active',
  created_at    BIGINT NOT NULL
);

CREATE TABLE IF NOT EXISTS app_user (
  id            VARCHAR(36) PRIMARY KEY,
  phone         VARCHAR(20) NOT NULL UNIQUE,
  password_hash VARCHAR(255),
  nickname      VARCHAR(64) NOT NULL,
  avatar        VARCHAR(500),
  status        VARCHAR(16) NOT NULL DEFAULT 'active',
  notify_json   TEXT,
  org_id        VARCHAR(36),
  created_at    BIGINT NOT NULL,
  last_login_at BIGINT
);

CREATE TABLE IF NOT EXISTS org_node (
  id         VARCHAR(36) PRIMARY KEY,
  parent_id  VARCHAR(36),
  name       VARCHAR(128) NOT NULL,
  sort_order INTEGER NOT NULL DEFAULT 0,
  created_at BIGINT NOT NULL
);

CREATE TABLE IF NOT EXISTS sms_code (
  id         VARCHAR(36) PRIMARY KEY,
  phone      VARCHAR(20) NOT NULL,
  code       VARCHAR(8) NOT NULL,
  purpose    VARCHAR(16) NOT NULL,
  expires_at BIGINT NOT NULL,
  used       BOOLEAN NOT NULL DEFAULT FALSE,
  created_at BIGINT NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_sms_phone ON sms_code(phone, purpose);

CREATE TABLE IF NOT EXISTS device (
  id          VARCHAR(36) PRIMARY KEY,
  user_id     VARCHAR(36) NOT NULL,
  device_id   VARCHAR(64) NOT NULL UNIQUE,
  name        VARCHAR(128) NOT NULL,
  platform    VARCHAR(32) NOT NULL,
  app_version VARCHAR(32) NOT NULL,
  public_key  TEXT,
  token_hash  VARCHAR(128) NOT NULL,
  status      VARCHAR(16) NOT NULL DEFAULT 'offline',
  enabled     BOOLEAN NOT NULL DEFAULT TRUE,
  last_seen   BIGINT,
  created_at  BIGINT NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_device_user ON device(user_id);

CREATE TABLE IF NOT EXISTS task (
  id             VARCHAR(36) PRIMARY KEY,
  user_id        VARCHAR(36) NOT NULL,
  device_id      VARCHAR(64),
  title          VARCHAR(300) NOT NULL,
  prompt         TEXT,
  summary        TEXT,
  status         VARCHAR(24) NOT NULL DEFAULT 'Pending',
  model          VARCHAR(128),
  pinned         BOOLEAN NOT NULL DEFAULT FALSE,
  artifacts_json TEXT,
  source         VARCHAR(16) NOT NULL DEFAULT 'mobile',
  created_at     BIGINT NOT NULL,
  updated_at     BIGINT NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_task_user ON task(user_id, updated_at);
CREATE INDEX IF NOT EXISTS idx_task_status ON task(status);

CREATE TABLE IF NOT EXISTS message (
  id         VARCHAR(36) PRIMARY KEY,
  task_id    VARCHAR(36) NOT NULL,
  role       VARCHAR(16) NOT NULL,
  content    TEXT NOT NULL,
  tools_json TEXT,
  created_at BIGINT NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_message_task ON message(task_id, created_at);

CREATE TABLE IF NOT EXISTS notification (
  id         VARCHAR(36) PRIMARY KEY,
  user_id    VARCHAR(36),
  title      VARCHAR(200) NOT NULL,
  content    TEXT NOT NULL,
  type       VARCHAR(32) NOT NULL DEFAULT 'system',
  channel    VARCHAR(32) NOT NULL DEFAULT 'inbox',
  status     VARCHAR(16) NOT NULL DEFAULT 'sent',
  created_at BIGINT NOT NULL
);

CREATE TABLE IF NOT EXISTS model_preset (
  id            VARCHAR(36) PRIMARY KEY,
  provider      VARCHAR(32) NOT NULL,
  name          VARCHAR(64) NOT NULL,
  base_url      VARCHAR(500),
  default_model VARCHAR(128),
  api_key_mask  VARCHAR(64),
  api_key_enc   TEXT,
  enabled       BOOLEAN NOT NULL DEFAULT TRUE,
  created_at    BIGINT NOT NULL
);

CREATE TABLE IF NOT EXISTS api_connector (
  id           VARCHAR(36) PRIMARY KEY,
  name         VARCHAR(128) NOT NULL,
  base_url     VARCHAR(500) NOT NULL,
  auth_type    VARCHAR(16) NOT NULL DEFAULT 'none',
  auth_mask    VARCHAR(64),
  auth_config_enc TEXT,
  endpoints    TEXT,
  enabled      BOOLEAN NOT NULL DEFAULT TRUE,
  created_at   BIGINT NOT NULL
);

CREATE TABLE IF NOT EXISTS db_template (
  id            VARCHAR(36) PRIMARY KEY,
  name          VARCHAR(128) NOT NULL,
  db_type       VARCHAR(16) NOT NULL,
  host          VARCHAR(255),
  port          INTEGER,
  database_name VARCHAR(128),
  username      VARCHAR(128),
  password_mask VARCHAR(64),
  password_enc  TEXT,
  read_only     BOOLEAN NOT NULL DEFAULT TRUE,
  enabled       BOOLEAN NOT NULL DEFAULT TRUE,
  note          VARCHAR(500),
  created_at    BIGINT NOT NULL
);

CREATE TABLE IF NOT EXISTS db_audit (
  id              VARCHAR(36) PRIMARY KEY,
  user_id         VARCHAR(36),
  device_id       VARCHAR(64),
  connection_id   VARCHAR(36),
  connection_name VARCHAR(128),
  action          VARCHAR(16) NOT NULL,
  sql_digest      VARCHAR(500),
  duration_ms     BIGINT,
  status          VARCHAR(16) NOT NULL,
  row_count       INTEGER,
  created_at      BIGINT NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_audit_created ON db_audit(created_at);

CREATE TABLE IF NOT EXISTS device_command (
  id         VARCHAR(36) PRIMARY KEY,
  device_id  VARCHAR(64) NOT NULL,
  user_id    VARCHAR(36) NOT NULL,
  task_id    VARCHAR(36),
  payload    TEXT NOT NULL,
  status     VARCHAR(16) NOT NULL DEFAULT 'pending',
  created_at BIGINT NOT NULL,
  expires_at BIGINT NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_command_device ON device_command(device_id, status);

CREATE TABLE IF NOT EXISTS wechat_binding (
  id         VARCHAR(36) PRIMARY KEY,
  user_id    VARCHAR(36) NOT NULL,
  openid     VARCHAR(128) UNIQUE,
  mp_openid  VARCHAR(128),
  web_openid VARCHAR(128),
  unionid    VARCHAR(128),
  created_at BIGINT NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_wechat_binding_user ON wechat_binding(user_id);
CREATE INDEX IF NOT EXISTS idx_wechat_binding_unionid ON wechat_binding(unionid);

CREATE TABLE IF NOT EXISTS wechat_login_session (
  state       VARCHAR(64) PRIMARY KEY,
  status      VARCHAR(16) NOT NULL DEFAULT 'pending',
  web_openid  VARCHAR(128),
  unionid     VARCHAR(128),
  user_id     VARCHAR(36),
  bind_ticket VARCHAR(64),
  expires_at  BIGINT NOT NULL,
  created_at  BIGINT NOT NULL,
  updated_at  BIGINT NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_wechat_login_expires ON wechat_login_session(expires_at);

CREATE TABLE IF NOT EXISTS system_setting (
  setting_key   VARCHAR(64) PRIMARY KEY,
  setting_value TEXT NOT NULL,
  updated_at    BIGINT NOT NULL
);

CREATE TABLE IF NOT EXISTS artifact_blob (
  id         VARCHAR(36) PRIMARY KEY,
  task_id    VARCHAR(36) NOT NULL,
  name       VARCHAR(300) NOT NULL,
  mime       VARCHAR(128),
  size_bytes BIGINT NOT NULL DEFAULT 0,
  content    BYTEA,
  created_at BIGINT NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_artifact_blob_task ON artifact_blob(task_id, name);

CREATE TABLE IF NOT EXISTS audit_event (
  id                VARCHAR(36) PRIMARY KEY,
  user_id           VARCHAR(36),
  device_id         VARCHAR(64),
  task_id           VARCHAR(36),
  category          VARCHAR(32) NOT NULL,
  action            VARCHAR(96) NOT NULL,
  target            VARCHAR(300),
  detail            TEXT,
  model             VARCHAR(128),
  prompt_tokens     BIGINT NOT NULL DEFAULT 0,
  completion_tokens BIGINT NOT NULL DEFAULT 0,
  total_tokens      BIGINT NOT NULL DEFAULT 0,
  duration_ms       BIGINT NOT NULL DEFAULT 0,
  status            VARCHAR(16) NOT NULL DEFAULT 'success',
  created_at        BIGINT NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_audit_event_time ON audit_event(created_at);
CREATE INDEX IF NOT EXISTS idx_audit_event_user ON audit_event(user_id, created_at);
CREATE INDEX IF NOT EXISTS idx_audit_event_category ON audit_event(category, created_at);

CREATE TABLE IF NOT EXISTS app_release (
  id           VARCHAR(36) PRIMARY KEY,
  platform     VARCHAR(24) NOT NULL,
  version      VARCHAR(32) NOT NULL,
  download_url VARCHAR(1000) NOT NULL,
  notes        TEXT,
  enabled      BOOLEAN NOT NULL DEFAULT TRUE,
  created_at   BIGINT NOT NULL,
  updated_at   BIGINT NOT NULL
);

CREATE TABLE IF NOT EXISTS doc (
  id              VARCHAR(36) PRIMARY KEY,
  title           VARCHAR(300) NOT NULL,
  category        VARCHAR(100) NOT NULL DEFAULT '未分类',
  summary         TEXT,
  tags            VARCHAR(500),
  status          VARCHAR(20) NOT NULL DEFAULT 'draft',
  current_version VARCHAR(32),
  org_id          VARCHAR(36),
  created_by      VARCHAR(36),
  created_at      BIGINT NOT NULL,
  updated_at      BIGINT NOT NULL
);

CREATE TABLE IF NOT EXISTS doc_version (
  id           VARCHAR(36) PRIMARY KEY,
  doc_id       VARCHAR(36) NOT NULL,
  version      VARCHAR(32) NOT NULL,
  markdown     TEXT NOT NULL,
  summary      TEXT,
  source_name  VARCHAR(300),
  source_mime  VARCHAR(128),
  status       VARCHAR(20) NOT NULL DEFAULT 'draft',
  published_at BIGINT,
  created_by   VARCHAR(36),
  created_at   BIGINT NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_doc_version_doc ON doc_version(doc_id, created_at);

CREATE TABLE IF NOT EXISTS doc_section (
  id           VARCHAR(36) PRIMARY KEY,
  doc_id       VARCHAR(36) NOT NULL,
  version_id   VARCHAR(36) NOT NULL,
  anchor       VARCHAR(200),
  heading_path VARCHAR(1000),
  ord          INT NOT NULL DEFAULT 0,
  content      TEXT NOT NULL,
  summary      TEXT,
  tokens       INT NOT NULL DEFAULT 0
);
CREATE INDEX IF NOT EXISTS idx_doc_section_version ON doc_section(version_id, ord);

-- ============================================================
-- 组织级权限：管理员组织范围 / 模块权限 / 资源组织归属
-- 语句均为幂等，可重复执行
-- ============================================================

-- 管理员可管理的组织节点（直接分配；实际权限含其全部下级节点）
CREATE TABLE IF NOT EXISTS model_ontology (
  id                   VARCHAR(36) PRIMARY KEY,
  name                 VARCHAR(200) NOT NULL,
  description          TEXT,
  semantic_description TEXT,
  graph_json           TEXT NOT NULL DEFAULT '{}',
  enabled              BOOLEAN NOT NULL DEFAULT TRUE,
  org_id               VARCHAR(36),
  created_by           VARCHAR(36),
  created_at           BIGINT NOT NULL,
  updated_at           BIGINT NOT NULL,
  owner                VARCHAR(128),
  version              VARCHAR(32) NOT NULL DEFAULT 'v1.0',
  status               VARCHAR(20) NOT NULL DEFAULT 'published',
  published_at         BIGINT,
  reviewed_at          BIGINT
);
CREATE INDEX IF NOT EXISTS idx_model_ontology_org ON model_ontology(org_id);

-- 业务模型本体版本快照（发布时留存，支持变更评审与回滚参考）
CREATE TABLE IF NOT EXISTS ontology_version (
  id           VARCHAR(36) PRIMARY KEY,
  ontology_id  VARCHAR(36) NOT NULL,
  version      VARCHAR(32) NOT NULL,
  graph_json   TEXT NOT NULL DEFAULT '{}',
  note         TEXT,
  published_by VARCHAR(36),
  published_at BIGINT NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_ontology_version_onto ON ontology_version(ontology_id, published_at);

-- 业务模型本体 Action 草稿 / 审批 / 执行记录（外部动作仅通过 API 执行）
CREATE TABLE IF NOT EXISTS ontology_action_request (
  id             VARCHAR(36) PRIMARY KEY,
  ontology_id    VARCHAR(36) NOT NULL,
  action_node_id VARCHAR(64),
  action_key     VARCHAR(128) NOT NULL,
  action_name    VARCHAR(200),
  risk_level     VARCHAR(20) NOT NULL DEFAULT 'external',
  connector_id   VARCHAR(64),
  endpoint_name  VARCHAR(128),
  method         VARCHAR(16),
  path           TEXT,
  args_json      TEXT NOT NULL DEFAULT '{}',
  reason         TEXT,
  status         VARCHAR(20) NOT NULL DEFAULT 'pending',
  requester_id   VARCHAR(36),
  approver_id    VARCHAR(36),
  approval_note  TEXT,
  idempotency_key VARCHAR(200),
  result_json    TEXT,
  error          TEXT,
  created_at     BIGINT NOT NULL,
  updated_at     BIGINT NOT NULL,
  approved_at    BIGINT,
  executed_at    BIGINT
);
CREATE INDEX IF NOT EXISTS idx_ontology_action_req_onto ON ontology_action_request(ontology_id, created_at);
CREATE INDEX IF NOT EXISTS idx_ontology_action_req_status ON ontology_action_request(status, created_at);

-- Action 全链路审计日志（申请/审批/拒绝/执行/失败）
CREATE TABLE IF NOT EXISTS ontology_action_audit (
  id         VARCHAR(36) PRIMARY KEY,
  request_id VARCHAR(36) NOT NULL,
  ontology_id VARCHAR(36),
  action_key VARCHAR(128),
  event      VARCHAR(40) NOT NULL,
  actor_id   VARCHAR(36),
  actor_type VARCHAR(20) NOT NULL DEFAULT 'user',
  detail     TEXT,
  created_at BIGINT NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_ontology_action_audit_req ON ontology_action_audit(request_id, created_at);

-- 业务模型本体治理反馈（AI 使用中的纠正/缺口/建议，供管理员整改）
CREATE TABLE IF NOT EXISTS ontology_feedback (
  id          VARCHAR(36) PRIMARY KEY,
  ontology_id VARCHAR(36) NOT NULL,
  entity_name VARCHAR(200),
  action_key  VARCHAR(128),
  kind        VARCHAR(32) NOT NULL DEFAULT 'suggestion',
  content     TEXT NOT NULL,
  status      VARCHAR(20) NOT NULL DEFAULT 'open',
  created_by  VARCHAR(36),
  created_at  BIGINT NOT NULL,
  resolved_at BIGINT,
  resolution  TEXT
);
CREATE INDEX IF NOT EXISTS idx_ontology_feedback_onto ON ontology_feedback(ontology_id, created_at);

CREATE TABLE IF NOT EXISTS admin_org (
  admin_id VARCHAR(36) NOT NULL,
  org_id   VARCHAR(36) NOT NULL,
  PRIMARY KEY (admin_id, org_id)
);

-- 管理员可操作的管理后台模块
CREATE TABLE IF NOT EXISTS admin_module (
  admin_id VARCHAR(36) NOT NULL,
  module   VARCHAR(64) NOT NULL,
  PRIMARY KEY (admin_id, module)
);

ALTER TABLE admin_user    ADD COLUMN IF NOT EXISTS is_super BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE api_connector ADD COLUMN IF NOT EXISTS org_id VARCHAR(36);
ALTER TABLE db_template   ADD COLUMN IF NOT EXISTS org_id VARCHAR(36);

CREATE INDEX IF NOT EXISTS idx_admin_org_org ON admin_org(org_id);
CREATE INDEX IF NOT EXISTS idx_api_connector_org ON api_connector(org_id);
CREATE INDEX IF NOT EXISTS idx_db_template_org ON db_template(org_id);
CREATE INDEX IF NOT EXISTS idx_doc_org ON doc(org_id);
CREATE INDEX IF NOT EXISTS idx_app_user_org ON app_user(org_id);
