package org.json;
public class JSONObject {
 private final String raw; public JSONObject(String s) throws JSONException {if(s==null||!s.startsWith("{"))throw new JSONException("bad object");raw=s;}
 public boolean has(String k){return raw.contains("\""+k+"\":");} public boolean isNull(String k){return raw.contains("\""+k+"\":null");}
 public String getString(String key) throws JSONException { String marker="\""+key+"\":\"";int i=raw.indexOf(marker);if(i<0)throw new JSONException("missing");i+=marker.length();StringBuilder s=new StringBuilder();boolean esc=false;for(;i<raw.length();i++){char c=raw.charAt(i);if(esc){s.append(c=='n'?'\n':c);esc=false;}else if(c=='\\')esc=true;else if(c=='\"')return s.toString();else s.append(c);}throw new JSONException("truncated");}
}
