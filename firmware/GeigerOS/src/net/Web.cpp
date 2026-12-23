// SPDX-License-Identifier: CC-BY-NC-SA-4.0
// Copyright (c) 2021-2026 Marvin Ramm - https://github.com/marvinramm

#include "Web.h"

#include <ESPmDNS.h>
#include <Preferences.h>
#include <WiFi.h>
#include <esp_http_server.h>
#include <lwip/priv/tcpip_priv.h>
#include <lwip/udp.h>

#include "../app/Api.h"
#include "../app/Io.h"
#include "../app/Settings.h"
#include "../app/Updater.h"
#include "../hal/Board.h"
#include "../hal/Storage.h"
#include "../ui/Lvgl.h"
#include "Ble.h"
#if __has_include("WebPage.h")
#include "WebPage.h"
#else
static const uint8_t WEB_PAGE[] = { 0 };
static const size_t WEB_PAGE_SIZE = 0;
#define WEB_PAGE_ETAG "\"0\""
#endif

namespace web {

static constexpr int MAX_CLIENTS = 4;
static constexpr size_t MAX_MESSAGE = 2048;
static constexpr uint32_t PIN_SHOWN_MS = 120000;
static constexpr uint32_t LOCKOUT_MS = 60000;

struct Client {
  int socket = -1;
  bool loggedIn = false;
};

static httpd_handle_t server;
static udp_pcb *dns;
static Client list[MAX_CLIENTS];
static SemaphoreHandle_t mutex = xSemaphoreCreateMutex();
static uint32_t appliedVersion;
static uint8_t appliedMode;
static String appliedSsid, appliedPass;
static volatile bool browserSeen;
static uint32_t loginPin;
static volatile uint32_t pinRequested;  // time, 0 = nobody is waiting
static uint8_t wrongPins;
static uint32_t lockedAt;
static String token;

struct Lock {
  Lock() { xSemaphoreTake(mutex, portMAX_DELAY); }
  ~Lock() { xSemaphoreGive(mutex); }
};

// --- Login -------------------------------------------------------------------

static void newPin() {
  loginPin = 100000 + esp_random() % 900000;
}

static void loadToken(bool renew) {
  Preferences p;
  p.begin("gmzweb", false);
  token = renew ? String() : p.getString("token");
  if (token.length() != 32) {
    char t[33];
    for (int i = 0; i < 4; i++) snprintf(t + 8 * i, 9, "%08x", (unsigned)esp_random());
    token = t;
    p.putString("token", token);
  }
  p.end();
}

static bool sameText(const String &a, const String &b) {  // takes the same time wherever the first difference is
  if (a.length() != b.length()) return false;
  uint8_t diff = 0;
  for (size_t i = 0; i < a.length(); i++) diff |= a[i] ^ b[i];
  return diff == 0;
}

static bool authorized(httpd_req_t *r) {
  char value[40];
  return httpd_req_get_hdr_value_str(r, "X-Token", value, sizeof(value)) == ESP_OK && sameText(value, token);
}

// --- Sending -----------------------------------------------------------------

struct Message {
  int socket;  // -1: all logged-in browsers
  size_t length;
  char text[];
};

static void sendNow(void *arg) {  // runs in the server task
  Message *m = (Message *)arg;
  int sockets[MAX_CLIENTS], n = 0;
  {
    Lock lock;
    for (const Client &c : list) {
      if (c.socket >= 0 && (m->socket == c.socket || (m->socket < 0 && c.loggedIn))) sockets[n++] = c.socket;
    }
  }
  for (int i = 0; i < n; i++) {
    httpd_ws_frame_t f = {};
    f.type = HTTPD_WS_TYPE_TEXT;
    f.payload = (uint8_t *)m->text;
    f.len = m->length;
    if (httpd_ws_send_frame_async(server, sockets[i], &f) != ESP_OK) httpd_sess_trigger_close(server, sockets[i]);
  }
  free(m);
}

static void queue(int socket, const String &json) {
  if (!server) return;
  Message *m = (Message *)malloc(sizeof(Message) + json.length() + 1);
  if (!m) return;
  m->socket = socket;
  m->length = json.length();
  memcpy(m->text, json.c_str(), json.length() + 1);
  if (httpd_queue_work(server, sendNow, m) != ESP_OK) free(m);
}

void broadcast(const String &json) {
  if (clients()) queue(-1, json);
}

// --- Requests ----------------------------------------------------------------

static void login(int socket, JsonDocument &in) {
  JsonDocument out;
  out["id"] = in["id"];
  String cmd = in["cmd"] | "";
  bool ok = false;
  if (lockedAt && millis() - lockedAt >= LOCKOUT_MS) {
    lockedAt = 0;
    wrongPins = 0;
  }

  if (cmd == "hello") {
    api::identity(out.as<JsonObject>());
    out["ok"] = true;
    if (!lockedAt) pinRequested = millis() | 1;
  } else if (cmd == "auth") {
    if (in["token"].is<const char *>()) {
      ok = sameText(in["token"].as<String>(), token);
    } else if (!lockedAt) {
      ok = in["pin"].as<String>() == String(loginPin);
      if (!ok && ++wrongPins >= 5) {
        lockedAt = millis() | 1;
        pinRequested = 0;
        newPin();
      }
    }
    out["ok"] = ok;
    if (ok) {
      api::identity(out.as<JsonObject>());
      out["token"] = token;
      wrongPins = 0;
      pinRequested = 0;
      if (!in["token"].is<const char *>()) newPin();  // every PIN works once
      Lock lock;
      for (Client &c : list) {
        if (c.socket == socket) c.loggedIn = true;
      }
    } else {
      out["err"] = "auth";
      if (lockedAt) out["wait"] = (LOCKOUT_MS - (millis() - lockedAt)) / 1000 + 1;
    }
  } else {
    out["ok"] = false;
    out["err"] = "auth";
  }
  String text;
  serializeJson(out, text);
  queue(socket, text);
}

// Browsers tell which page opens the connection. Only the page of this device may do that, not any website
// the user happens to visit. Programs that aren't browsers don't send an origin.
static bool sameOrigin(httpd_req_t *r) {
  char origin[80], host[64];
  if (!httpd_req_get_hdr_value_len(r, "Origin")) return true;
  if (httpd_req_get_hdr_value_str(r, "Origin", origin, sizeof(origin)) != ESP_OK || httpd_req_get_hdr_value_str(r, "Host", host, sizeof(host)) != ESP_OK) return false;
  if (strncmp(origin, "http://", 7) || strcasecmp(origin + 7, host)) return false;
  // Foreign names can be made to point to this address, so only an IP address or the own name is accepted
  String own = board::deviceName();
  if (!strncasecmp(host, own.c_str(), own.length()) && (host[own.length()] == '.' || !host[own.length()] || host[own.length()] == ':')) return true;
  return strspn(host, "0123456789.:") == strlen(host);
}

static esp_err_t onSocket(httpd_req_t *r) {
  int socket = httpd_req_to_sockfd(r);
  if (r->method == HTTP_GET) {  // the handshake is complete
    if (!sameOrigin(r)) return ESP_FAIL;
    Lock lock;
    for (Client &c : list) {
      if (c.socket < 0) {
        c.socket = socket;
        c.loggedIn = false;
        return ESP_OK;
      }
    }
    return ESP_FAIL;
  }
  httpd_ws_frame_t f = {};
  if (httpd_ws_recv_frame(r, &f, 0) != ESP_OK || f.len > MAX_MESSAGE) return ESP_FAIL;
  char *text = (char *)malloc(f.len + 1);
  if (!text) return ESP_FAIL;
  f.payload = (uint8_t *)text;
  esp_err_t e = f.len ? httpd_ws_recv_frame(r, &f, f.len) : ESP_OK;
  text[f.len] = 0;
  if (e == ESP_OK && f.type == HTTPD_WS_TYPE_TEXT) {
    bool loggedIn = false;
    {
      Lock lock;
      for (const Client &c : list) {
        if (c.socket == socket) loggedIn = c.loggedIn;
      }
    }
    if (loggedIn) {
      api::handle(text, f.len, api::Channel::Web, [socket](const String &answer) { queue(socket, answer); });
    } else {
      JsonDocument in;
      if (!deserializeJson(in, text)) login(socket, in);
    }
  }
  free(text);
  return e;
}

static esp_err_t onPage(httpd_req_t *r) {
  char tag[40];
  httpd_resp_set_hdr(r, "Cache-Control", "no-cache");
  httpd_resp_set_hdr(r, "ETag", WEB_PAGE_ETAG);
  if (httpd_req_get_hdr_value_str(r, "If-None-Match", tag, sizeof(tag)) == ESP_OK && !strcmp(tag, WEB_PAGE_ETAG)) {
    httpd_resp_set_status(r, "304 Not Modified");
    return httpd_resp_send(r, nullptr, 0);
  }
  httpd_resp_set_type(r, "text/html; charset=utf-8");
  httpd_resp_set_hdr(r, "Content-Encoding", "gzip");
  httpd_resp_set_hdr(r, "X-Frame-Options", "DENY");
  httpd_resp_set_hdr(r, "X-Content-Type-Options", "nosniff");
  return httpd_resp_send(r, (const char *)WEB_PAGE, WEB_PAGE_SIZE);
}

static esp_err_t answer(httpd_req_t *r, const char *status, const char *error) {
  char text[48];
  if (error) snprintf(text, sizeof(text), "{\"ok\":false,\"err\":\"%s\"}", error);
  httpd_resp_set_status(r, status);
  httpd_resp_set_type(r, "application/json");
  return httpd_resp_sendstr(r, error ? text : "{\"ok\":true}");
}

static bool receive(httpd_req_t *r, uint8_t *to, size_t length) {
  int timeouts = 0;
  while (length) {
    int n = httpd_req_recv(r, (char *)to, length);
    if (n == HTTPD_SOCK_ERR_TIMEOUT && ++timeouts < 6) continue;
    if (n <= 0) return false;
    timeouts = 0;
    to += n;
    length -= n;
  }
  return true;
}

static esp_err_t onUpdate(httpd_req_t *r) {
  if (!authorized(r)) return answer(r, "401 Unauthorized", "auth");
  PackageHeader header;
  if (r->content_len <= sizeof(header)) return answer(r, "400 Bad Request", "package");
  if (!receive(r, (uint8_t *)&header, sizeof(header))) return ESP_FAIL;
  if (r->content_len != sizeof(header) + (size_t)header.size && !memcmp(header.magic, "GMZF", 4)) return answer(r, "400 Bad Request", "size");
  updater::abort();  // an upload over Wi-Fi always starts from the beginning
  uint32_t position;
  PackageError e = updater::begin(header, updater::Source::Web, position);
  if (e != PackageError::None) return answer(r, "409 Conflict", errorKey(e));

  uint8_t *block = (uint8_t *)malloc(4096);
  bool complete = block != nullptr;
  for (uint32_t left = header.size; complete && left;) {
    size_t n = min<uint32_t>(left, 4096);
    complete = receive(r, block, n) && updater::write(block, n) == PackageError::None;
    left -= n;
  }
  free(block);
  if (!complete) {
    updater::abort();
    return answer(r, "400 Bad Request", errorKey(updater::status().error));
  }
  e = updater::finish();
  if (e != PackageError::None) return answer(r, "400 Bad Request", errorKey(e));
  esp_err_t sent = answer(r, "200 OK", nullptr);
  updater::restartSoon();
  return sent;
}

static esp_err_t onLog(httpd_req_t *r) {
  if (!authorized(r)) return answer(r, "401 Unauthorized", "auth");
  char query[96], name[48];
  if (httpd_req_get_url_query_str(r, query, sizeof(query)) != ESP_OK || httpd_query_key_value(query, "name", name, sizeof(name)) != ESP_OK) return answer(r, "400 Bad Request", "range");
  for (const char *p = name; *p; p++) {
    if (!isalnum(*p) && *p != '.' && *p != '_' && *p != '-') return answer(r, "400 Bad Request", "range");
  }
  if (storage::state() != storage::State::Mounted || strstr(name, "..")) return answer(r, "404 Not Found", "card");
  File f = SD.open(String(storage::LOG_FOLDER) + "/" + name);
  if (!f || f.isDirectory()) return answer(r, "404 Not Found", "card");
  httpd_resp_set_type(r, "text/plain; charset=utf-8");
  char *block = (char *)malloc(2048);
  esp_err_t e = block ? ESP_OK : ESP_FAIL;
  while (e == ESP_OK) {
    size_t n = f.read((uint8_t *)block, 2048);
    if (n == 0 || n > 2048) break;
    e = httpd_resp_send_chunk(r, block, n);
  }
  free(block);
  if (e == ESP_OK) e = httpd_resp_send_chunk(r, nullptr, 0);
  return e;
}

// In the device's own network every unknown address leads to the page. Phones open it by themselves then.
static esp_err_t onUnknown(httpd_req_t *r, httpd_err_code_t) {
  if (appliedMode == 1) {
    httpd_resp_set_status(r, "302 Found");
    httpd_resp_set_hdr(r, "Location", "http://192.168.4.1/");
    return httpd_resp_send(r, nullptr, 0);
  }
  httpd_resp_send_err(r, HTTPD_404_NOT_FOUND, nullptr);
  return ESP_FAIL;
}

// The first browser needs the memory of Bluetooth, so the answer waits until the I/O task has switched it off
static esp_err_t onOpen(httpd_handle_t, int) {
  browserSeen = true;
  if (ble::active()) io::post([] {});  // wakes the task
  for (int i = 0; i < 300 && ble::active(); i++) delay(10);
  return ESP_OK;
}

static void onClose(httpd_handle_t, int socket) {
  {
    Lock lock;
    for (Client &c : list) {
      if (c.socket == socket) c = Client();
    }
  }
  close(socket);
}

// --- Name server of the own network ------------------------------------------

// Answers every question with the own address, so phones find the page by themselves. The DNSServer class of
// Arduino needs a task of its own for that, and memory is scarce while Wi-Fi and Bluetooth are both on.
static void onQuestion(void *, udp_pcb *pcb, pbuf *p, const ip_addr_t *from, u16_t port) {
  uint8_t q[280];
  uint16_t n = pbuf_copy_partial(p, q, sizeof(q) - 16, 0);
  bool fits = p->tot_len == n;
  pbuf_free(p);
  if (!fits || n < 17 || (q[2] & 0xF8) || q[4] || q[5] != 1) return;  // only normal requests with one question
  uint16_t end = 12;
  while (end < n && q[end]) end += q[end] + 1;
  end += 5;  // zero, type, class
  if (end > n) return;
  bool ipv4 = q[end - 4] == 0 && (q[end - 3] == 1 || q[end - 3] == 255);
  q[2] = 0x84 | (q[2] & 1);
  q[3] = 0;
  q[6] = 0;
  q[7] = ipv4;
  memset(q + 8, 0, 4);
  if (ipv4) {
    const uint8_t head[12] = { 0xC0, 12, 0, 1, 0, 1, 0, 0, 0, 30, 0, 4 };
    memcpy(q + end, head, 12);
    uint32_t own = WiFi.softAPIP();
    memcpy(q + end + 12, &own, 4);
    end += 16;
  }
  pbuf *answer = pbuf_alloc(PBUF_TRANSPORT, end, PBUF_RAM);
  if (!answer) return;
  pbuf_take(answer, q, end);
  udp_sendto(pcb, answer, from, port);
  pbuf_free(answer);
}

static void startDns() {
  LOCK_TCPIP_CORE();
  dns = udp_new();
  if (dns && udp_bind(dns, IP_ADDR_ANY, 53) == ERR_OK) udp_recv(dns, onQuestion, nullptr);
  UNLOCK_TCPIP_CORE();
}

static void stopDns() {
  LOCK_TCPIP_CORE();
  if (dns) udp_remove(dns);
  dns = nullptr;
  UNLOCK_TCPIP_CORE();
}

// --- Wi-Fi -------------------------------------------------------------------

static void startServer() {
  httpd_config_t c = HTTPD_DEFAULT_CONFIG();
  c.stack_size = 6144;
  c.max_open_sockets = 6;
  c.lru_purge_enable = true;
  c.open_fn = onOpen;
  c.close_fn = onClose;
  c.core_id = 0;
  c.recv_wait_timeout = 5;
  if (httpd_start(&server, &c) != ESP_OK) {
    server = nullptr;
    return;
  }
  static const httpd_uri_t ROUTES[] = {
    { .uri = "/", .method = HTTP_GET, .handler = onPage, .user_ctx = nullptr, .is_websocket = false, .handle_ws_control_frames = false, .supported_subprotocol = nullptr },
    { .uri = "/ws", .method = HTTP_GET, .handler = onSocket, .user_ctx = nullptr, .is_websocket = true, .handle_ws_control_frames = false, .supported_subprotocol = nullptr },
    { .uri = "/update", .method = HTTP_POST, .handler = onUpdate, .user_ctx = nullptr, .is_websocket = false, .handle_ws_control_frames = false, .supported_subprotocol = nullptr },
    { .uri = "/log", .method = HTTP_GET, .handler = onLog, .user_ctx = nullptr, .is_websocket = false, .handle_ws_control_frames = false, .supported_subprotocol = nullptr },
  };
  for (const httpd_uri_t &u : ROUTES) httpd_register_uri_handler(server, &u);
  httpd_register_err_handler(server, HTTPD_404_NOT_FOUND, onUnknown);
}

static void stop() {
  if (server) {
    httpd_stop(server);
    server = nullptr;
  }
  {
    Lock lock;
    for (Client &c : list) c = Client();
  }
  pinRequested = 0;
  browserSeen = false;
  if (dns) stopDns();
  if (appliedMode == 2) MDNS.end();
  WiFi.softAPdisconnect(true);
  WiFi.disconnect(true);
  WiFi.mode(WIFI_OFF);
}

static void start(const Settings &s) {
  if (token.isEmpty()) loadToken(false);
  if (!loginPin) newPin();
  String host = board::deviceName();
  host.toLowerCase();
  WiFi.persistent(false);
  WiFi.setHostname(host.c_str());
  if (s.wifi == 1) {
    WiFi.mode(WIFI_AP);
    WiFi.softAP(apName(), s.apPass, 1 + esp_random() % 3 * 5, 0, 4);  // channel 1, 6 or 11
    startDns();
  } else {
    WiFi.mode(WIFI_STA);
    WiFi.setAutoReconnect(true);
    WiFi.begin(s.ssid.c_str(), s.wifiPass.length() ? s.wifiPass.c_str() : nullptr);
  }
  startServer();
  if (s.wifi == 2 && MDNS.begin(host.c_str())) MDNS.addService("http", "tcp", 80);
}

void poll() {
  if (pinRequested && millis() - pinRequested > PIN_SHOWN_MS) pinRequested = 0;
  uint32_t v = settings::version();
  if (v == appliedVersion) return;
  appliedVersion = v;
  Settings s = settings::get();
  if (s.wifi == 2 && s.ssid.isEmpty()) s.wifi = 0;
  String pass = s.wifi == 1 ? s.apPass : s.wifiPass;
  String ssid = s.wifi == 2 ? s.ssid : String();
  if (s.wifi == appliedMode && (s.wifi == 0 || (ssid == appliedSsid && pass == appliedPass))) return;
  if (appliedMode) {
    delay(300);  // so the answer to the command that switches Wi-Fi still arrives
    stop();
  }
  appliedMode = s.wifi;
  appliedSsid = ssid;
  appliedPass = pass;
  if (s.wifi) {
    gfx::setCompact(ble::active());
    start(s);
  } else gfx::setCompact(false);
}

bool wanted() {
  Settings s = settings::get();
  return s.wifi == 1 || (s.wifi == 2 && s.ssid.length());
}

bool active() {
  return appliedMode != 0;
}

bool visited() {
  return browserSeen;
}

void suspend() {
  if (!appliedMode) return;
  stop();
  appliedMode = 0;
  appliedVersion = settings::version() - 1;  // so poll() starts it again
}

String apName() {
  return board::deviceName();
}

String address() {
  if (appliedMode == 1) return WiFi.softAPIP().toString();
  if (appliedMode == 2 && WiFi.isConnected()) return WiFi.localIP().toString();
  return String();
}

String url() {
  String a = address();
  return a.isEmpty() ? a : "http://" + a;
}

bool running() {
  return server != nullptr;
}

int clients() {
  if (!server) return 0;
  Lock lock;
  int n = 0;
  for (const Client &c : list) n += c.loggedIn;
  return n;
}

uint32_t pin() {
  return pinRequested ? loginPin : 0;
}

uint32_t currentPin() {
  return loginPin;
}

void hidePin() {
  pinRequested = 0;
}

void logoutAll() {
  loadToken(true);
  newPin();
  Lock lock;
  for (Client &c : list) {
    if (c.socket >= 0) httpd_sess_trigger_close(server, c.socket);
  }
}

}  // namespace web
