package io.local.rootward.shizuku;

import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.*;
import java.util.regex.*;
import org.json.*;

/** Local RPC for a single metered plug. Pin both the LAN address and Shelly's device ID. */
final class ShellyPlug implements OutletClient {
  final String origin;
  private final String password;
  private final URL rpc;
  private String device, lastTag;
  private int id;

  static boolean localHost(String h) {
    if (h.matches("[a-zA-Z0-9][a-zA-Z0-9-]{0,62}\\.local")) return true;
    String[] n = h.split("\\.", -1);
    if (n.length != 4) return false;
    int[] ip = new int[4];
    for (int i = 0; i < 4; i++) {
      if (!n[i].matches("0|[1-9][0-9]{0,2}")) return false;
      ip[i] = Integer.parseInt(n[i]);
      if (ip[i] > 255) return false;
    }
    return ip[0] == 10
        || ip[0] == 192 && ip[1] == 168
        || ip[0] == 172 && ip[1] >= 16 && ip[1] <= 31;
  }

  ShellyPlug(String endpoint, String pinned, String password) throws IOException {
    URI uri;
    try {
      uri = URI.create(endpoint.trim());
    } catch (RuntimeException e) {
      throw new IOException("Shelly 地址无效");
    }
    if (!"http".equals(uri.getScheme())
        || uri.getHost() == null
        || !localHost(uri.getHost())
        || uri.getUserInfo() != null
        || uri.getQuery() != null
        || uri.getFragment() != null
        || !(uri.getPath().isEmpty() || uri.getPath().equals("/"))
        || uri.getPort() == 0
        || uri.getPort() > 65535) throw new IOException("Shelly 地址应为局域网 HTTP 地址或 .local 主机名");
    InetAddress ip = InetAddress.getByName(uri.getHost());
    if (!ip.isSiteLocalAddress()
        && !ip.isLinkLocalAddress()
        && !(ip instanceof Inet6Address && (ip.getAddress()[0] & 0xfe) == 0xfc))
      throw new IOException("Shelly 地址没有解析到局域网");
    origin = "http://" + uri.getRawAuthority();
    rpc = new URL("http", ip.getHostAddress(), uri.getPort(), "/rpc");
    this.password = password;
    device = pinned;
  }

  private static JSONObject json() {
    return new JSONObject();
  }

  private static JSONObject param(String key, Object value) throws JSONException {
    return json().put(key, value);
  }

  String verify() throws IOException {
    JSONObject data = call("Shelly.GetDeviceInfo", json());
    String reported = data.optString("id", "");
    if (!reported.matches("shelly(plusplugs|plugsg3|plugsg4)-[a-fA-F0-9]{12}")
        || !device.isEmpty() && !device.equals(reported))
      throw new IOException("Shelly 设备身份与支持的 Plug S 型号不匹配");
    String version = data.optString("ver", "");
    if (!version.matches("(?:[2-9]|[1-9][0-9]+)\\.[0-9]+\\.[0-9]+"))
      throw new IOException("Shelly 插座须使用支持动作标记的 2.0 或更新正式固件");
    device = reported;
    return device;
  }

  public HaSwitch.State read() throws IOException {
    try {
      JSONObject r = call("Switch.GetStatus", param("id", 0));
      if (r.optInt("id", -1) != 0 || !(r.opt("output") instanceof Boolean))
        throw new IOException("Shelly 开关回执无效");
      String tag = r.isNull("tag") ? "" : r.getString("tag"), source = r.optString("source", "");
      String mode = r.getBoolean("output") ? "on" : "off";
      String key = tag.matches("rw[0-9a-f]{16}") ? tag : "external/" + source + "/" + mode;
      double watts = r.optDouble("apower", Double.NaN);
      JSONObject energy = r.optJSONObject("aenergy");
      double wh = energy == null ? Double.NaN : energy.optDouble("total", Double.NaN);
      String meter = "墙端 " + fmt(watts, " W") + " · 累计 " + fmt(wh, " Wh");
      return new HaSwitch.State(mode, key, meter);
    } catch (JSONException e) {
      throw new IOException("Shelly 电表回执无效");
    }
  }

  private static String fmt(double value, String unit) {
    return Double.isNaN(value) || Double.isInfinite(value) || value < 0
        ? "未上报"
        : String.format(Locale.ROOT, "%.2f%s", value, unit);
  }

  public void set(boolean on) throws IOException {
    if (device.isEmpty()) throw new IOException("Shelly 尚未绑定");
    try {
      lastTag = "rw" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
      JSONObject q = param("id", 0).put("on", on).put("tag", lastTag);
      JSONObject ack = call("Switch.Set", q);
      if (!(ack.opt("was_on") instanceof Boolean) || ack.getBoolean("was_on") == on)
        throw new IOException("Shelly 开关在提交前已改变，请核对");
    } catch (JSONException e) {
      throw new IOException("Shelly 开关未确认");
    }
  }

  public boolean confirms(HaSwitch.State before, HaSwitch.State after, boolean on) {
    return after.mode.equals(on ? "on" : "off") && after.changed.equals(lastTag);
  }

  private JSONObject call(String method, JSONObject params) throws IOException {
    try {
      int request = ++id;
      JSONObject body =
          param("id", request).put("src", "rootward").put("method", method).put("params", params);
      if (!device.isEmpty()) body.put("dst", device);
      String auth = null;
      for (int attempt = 0; attempt < 2; attempt++) {
        HttpURLConnection c = (HttpURLConnection) rpc.openConnection(Proxy.NO_PROXY);
        try {
          c.setInstanceFollowRedirects(false);
          c.setUseCaches(false);
          c.setConnectTimeout(3500);
          c.setReadTimeout(4000);
          c.setRequestMethod("POST");
          c.setDoOutput(true);
          c.setRequestProperty("Content-Type", "application/json");
          if (auth != null) c.setRequestProperty("Authorization", auth);
          byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
          c.setFixedLengthStreamingMode(bytes.length);
          try (OutputStream out = c.getOutputStream()) {
            out.write(bytes);
          }
          int code = c.getResponseCode();
          if (code == 401 && attempt == 0 && !password.isEmpty()) {
            auth = digest(c.getHeaderField("WWW-Authenticate"), device, password);
            continue;
          }
          if (code != 200) throw new IOException("Shelly 返回 HTTP " + code);
          try (InputStream in = c.getInputStream();
              ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] b = new byte[1024];
            int n;
            while ((n = in.read(b)) != -1) {
              if (out.size() + n > 32768) throw new IOException("Shelly 响应过长");
              out.write(b, 0, n);
            }
            JSONObject frame = new JSONObject(out.toString("UTF-8"));
            if (!frame.has("id")
                || frame.getInt("id") != request
                || frame.has("error")
                || !device.isEmpty() && !device.equals(frame.optString("src")))
              throw new IOException("Shelly 身份或动作回执未确认");
            JSONObject result = frame.getJSONObject("result");
            if (method.equals("Shelly.GetDeviceInfo")
                && !frame.optString("src").equals(result.optString("id")))
              throw new IOException("Shelly 设备信息与回执来源不同");
            return result;
          }
        } finally {
          c.disconnect();
        }
      }
    } catch (JSONException e) {
      throw new IOException("Shelly 响应格式无效");
    }
    throw new IOException("Shelly 身份验证失败");
  }

  private static String sha(String s) throws IOException {
    try {
      StringBuilder h = new StringBuilder();
      for (byte b : MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)))
        h.append(String.format(Locale.ROOT, "%02x", b & 255));
      return h.toString();
    } catch (NoSuchAlgorithmException e) {
      throw new IOException(e);
    }
  }

  static String digest(String header, String device, String password) throws IOException {
    if (header == null || !header.regionMatches(true, 0, "Digest ", 0, 7) || header.length() > 2000)
      throw new IOException("Shelly 未提供支持的摘要认证");
    Map<String, String> values = new HashMap<>();
    Matcher m = Pattern.compile("([a-zA-Z]+)=(?:\"([^\"]*)\"|([^, ]+))").matcher(header);
    while (m.find())
      values.put(m.group(1).toLowerCase(Locale.ROOT), m.group(2) != null ? m.group(2) : m.group(3));
    String realm = values.get("realm"), nonce = values.get("nonce");
    if (realm == null
        || !realm.matches("shelly[a-z0-9-]{1,75}")
        || !device.isEmpty() && !device.equals(realm)
        || nonce == null
        || !nonce.matches("[a-zA-Z0-9+/=_-]{1,400}")
        || !"SHA-256".equalsIgnoreCase(values.get("algorithm"))
        || !"auth".equals(values.get("qop"))) throw new IOException("Shelly 身份验证参数不匹配");
    String cnonce = UUID.randomUUID().toString().replace("-", "");
    String response =
        sha(
            sha("admin:" + realm + ":" + password)
                + ":"
                + nonce
                + ":00000001:"
                + cnonce
                + ":auth:"
                + sha("POST:/rpc"));
    return "Digest username=\"admin\", realm=\""
        + realm
        + "\", nonce=\""
        + nonce
        + "\", uri=\"/rpc\", algorithm=SHA-256, response=\""
        + response
        + "\", qop=auth, nc=00000001, cnonce=\""
        + cnonce
        + "\"";
  }
}
