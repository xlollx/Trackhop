import okhttp3.*; import java.util.*;
public class Gold {
  static String q(String s){ StringBuilder b=new StringBuilder(); for(char c: s.toCharArray()) if(c<0x20||c>0x7e||c=='|'||c=='\\') b.append(String.format("\\u%04x",(int)c)); else b.append(c); return b.toString(); }
  static String d(HttpUrl u){ if(u==null) return "null"; StringBuilder b=new StringBuilder(u.toString()+" "+u.scheme()+" "+u.host()+" "+u.port()+" "+u.encodedPath()+" "+u.pathSegments()+" "+u.encodedQuery()+" "+u.encodedFragment()+" "+u.username()+" "+u.password());
    for(String n: u.queryParameterNames()) b.append(" "+n+"="+u.queryParameterValues(n)); return b.toString(); }
  public static void main(String[] a){
    String[] in={"http://host","HTTP://HOST:80/","https://h:443/a","https://h:8443/a/","http://h/a/../b/./c","http://h/../../x","http://h/a/%2e%2E/b","http://h/a//b","http://h/a b?c d=e f&g","http://h/?a=b&a=c&d&=e&&","http://h/?q=%zz&w=100%","http://h/x%zz","http://h?x=1","http://h#frag ment","http://h/a?b#c?d","  http://h/x  ","http://u:p@h/","http://u%40x:p%3a@h:1/","http://a@b@c/","ftp://h/","h/x","","http://","http:///h/x","http:h/x","http:\\\\h\\x\\y","http://h:0/","http://h:65536/","http://h:abc/","http://h:/","http://192.168.1.20:4533/rest/ping.view?u=a&t=b&s=c","http://[::1]:4533/x","http://[2001:db8:0:0:1:0:0:1]/","http://[::ffff:192.168.0.1]/","http://[fe80::1%25en0]/","http://[1:2]/","http://b\u00fccher.de/\u00fc?\u00fc=\u00e8#\u00fc","http://\u65e5\u672c\u8a9e.jp/","http://H\u00d6ST.example/","http://a_b.lan/","http://a b/","http://a%20b/","http://ex%61mple.com/","http://h/\ud83c\udfa7?m=\ud83c\udfa7","http://h/a+b?c+d=e+f","http://h/'\"<>^`{}|?'\"<>^`{}|","http://h/a;b=c,d:e@f!$&*()","http://h/?a;b=c,d:e@f!$&*()/?","http://h/\ta\nb","http://h./x","http://.h/","http://a..b/","http://h/%2F%5C","http://h/?a=%26%3D%2B%20+","https://Music.Example.ORG/Rest/","http://h/?a=1#","http://h/?","http://h/#","http://h/%C3%A8?x=%C3%A8%FF"};
    for(String s: in) System.out.println("P|"+q(s)+"|"+q(d(HttpUrl.parse(s))));
    String[] bases={"http://h:4533/rest/ping?u=a#f","https://h/a/b/"}; String[] links={"/x","y","../z","?q=1","#g","//other/x","https://h/x","http:/x","http:x","","./","..","/a b","ftp://x/","http://h:1/x","\\x\\y","a:b"};
    for(String b: bases) for(String l: links) System.out.println("R|"+q(b)+"|"+q(l)+"|"+q(d(HttpUrl.parse(b).resolve(l))));
    String[] segs={"a b","a/b","\u00e8","..",".","%2e","%41","","a?b#c","a+b&c=d;e","\ud83c\udfa7","a\\b","x\ty"};
    for(String b: bases) for(String s: segs){ System.out.println("S|"+q(b)+"|"+q(s)+"|"+q(d(HttpUrl.parse(b).newBuilder().addPathSegment(s).build()))); System.out.println("M|"+q(b)+"|"+q(s)+"|"+q(d(HttpUrl.parse(b).newBuilder().addPathSegments(s).build()))); }
    String[] vals={"a b","a+b","a&b=c","\u00e8","%41","","a/b?c#d","'\"<>","!$()*,;:@[]\\^`{|}~","-._","\ud83c\udfa7","a\tb"};
    for(String v: vals){ System.out.println("Q|"+q(v)+"|"+q(d(HttpUrl.parse("http://h/x?z=1").newBuilder().addQueryParameter(v,v).setQueryParameter("z",v).addQueryParameter("n",null).build())));
      System.out.println("F|"+q(v)+"|"+q(form(v))); }
    System.out.println("D|"+q(d(HttpUrl.parse("http://h/x?a=1&b=2&a=3&%61=4&c").newBuilder().removeAllQueryParameters("a").build())));
    System.out.println("D|"+q(d(HttpUrl.parse("http://h/x?a=1&a=3").newBuilder().removeAllQueryParameters("a").build())));
    System.out.println("H|"+q(d(HttpUrl.parse("https://api.x.org/v1?a=1").newBuilder().scheme("http").host("127.0.0.1").port(8080).build())));
  }
  static String form(String v){ FormBody f=new FormBody.Builder().add(v,v).build(); return f.encodedName(0)+"="+f.encodedValue(0)+" "+f.contentType(); }
}
