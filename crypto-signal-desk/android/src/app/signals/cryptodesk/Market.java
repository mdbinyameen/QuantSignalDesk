package app.signals.cryptodesk;
import android.content.Context;
import android.content.SharedPreferences;
import org.json.*;
import javax.net.ssl.HttpsURLConnection;
import java.net.URL;
import java.io.*;
import java.util.*;
import java.nio.charset.StandardCharsets;
import java.text.NumberFormat;

final class Market {
 static final String[] COINS={"BTC","ETH","SOL","XRP","ADA","LINK","DOGE","AVAX","TAO","HYPE","PUMP"};
 static final String[] PAIRS={"XBTUSD","ETHUSD","SOLUSD","XRPUSD","ADAUSD","LINKUSD","DOGEUSD","AVAXUSD","TAOUSD","HYPEUSD","PUMPUSD"};
 /** The market score was designed on the first eight coins, so later additions do not enter it. */
 static final int CORE=8;
 static final int[] FRAMES={15,60,240,1440};
 static final String[] LABELS={"15M","1H","4H","1D"};
 static SharedPreferences prefs(Context c){return c.getSharedPreferences("crypto_desk",Context.MODE_PRIVATE);}
 static int coin(Context c){return safe(prefs(c).getInt("coin",0),COINS.length,0);}
 static int frame(Context c){return safe(prefs(c).getInt("frame",1),FRAMES.length,1);}
 private static int safe(int v,int length,int fallback){return v>=0&&v<length?v:fallback;}
 static String key(int coin,int frame){return "snapshot_"+coin+"_"+frame;}
 static String price(double p){NumberFormat f=NumberFormat.getCurrencyInstance(Locale.US);f.setMaximumFractionDigits(p<1?5:2);return f.format(p);}
 static class Snapshot {
  final List<SignalMath.Bar> bars;
  final double price;
  final long fetched;
  Snapshot(List<SignalMath.Bar> b,double p,long t){bars=b;price=p;fetched=t;}
 }
 static Snapshot parse(String data,long fetched) throws JSONException{return parse(data,fetched,160);}
 static Snapshot parse(String data,long fetched,int limit) throws JSONException{
  JSONObject j=new JSONObject(data);if(j.getJSONArray("error").length()>0)throw new JSONException("Exchange returned an error");
  JSONObject r=j.getJSONObject("result");Iterator<String> keys=r.keys();JSONArray rows=null;
  while(keys.hasNext()){String k=keys.next();if(!"last".equals(k)){rows=r.optJSONArray(k);break;}}
  if(rows==null||rows.length()<61)throw new JSONException("Insufficient data");
  double price=rows.getJSONArray(rows.length()-1).getDouble(4);
  if(!(price>0)||!Double.isFinite(price))throw new JSONException("Invalid price");
  List<SignalMath.Bar> a=new ArrayList<>();
  for(int i=Math.max(0,rows.length()-limit);i<rows.length()-1;i++){
   JSONArray b=rows.getJSONArray(i);
   double o=b.getDouble(1),h=b.getDouble(2),l=b.getDouble(3),c=b.getDouble(4),v=b.getDouble(6);
   if(!Double.isFinite(o)||!Double.isFinite(h)||!Double.isFinite(l)||!Double.isFinite(c)||!Double.isFinite(v)||l<=0||v<0||h<Math.max(o,c)||l>Math.min(o,c))throw new JSONException("Invalid candle");
   a.add(new SignalMath.Bar(b.getLong(0),o,h,l,c,v));
  }
  return new Snapshot(a,price,fetched);
 }
 static Snapshot cached(Context c,int coin,int frame){return cached(c,coin,frame,160);}
 static Snapshot cached(Context c,int coin,int frame,int limit){
  SharedPreferences p=prefs(c);String k=key(coin,frame),s=p.getString(k,null);
  try{return s==null?null:parse(s,p.getLong(k+"_time",0),limit);}catch(JSONException ex){return null;}
 }
 static Snapshot fetch(Context c,int coin,int frame) throws IOException,JSONException{return fetch(c,coin,frame,160);}
 static Snapshot fetch(Context c,int coin,int frame,int limit) throws IOException,JSONException{
  String raw=get("https://api.kraken.com/0/public/OHLC?pair="+PAIRS[coin]+"&interval="+FRAMES[frame]);long now=System.currentTimeMillis();
  Snapshot s=parse(raw,now,limit);String k=key(coin,frame);
  prefs(c).edit().putString(k,raw).putLong(k+"_time",now).apply();return s;
 }
 /** Kraken answers under its own older names for four of the pairs. */
 private static final String[] TICKERS={"XXBTZUSD","XETHZUSD","SOLUSD","XXRPZUSD","ADAUSD","LINKUSD","XDGUSD","AVAXUSD","TAOUSD","HYPEUSD","PUMPUSD"};
 /** Last traded prices for every coin in one small request; NaN where Kraken sent none. */
 static double[] prices() throws IOException,JSONException{
  JSONObject all=kraken("Ticker?pair="+String.join(",",PAIRS));double[] out=new double[PAIRS.length];
  for(int i=0;i<out.length;i++){
   JSONObject t=all.optJSONObject(TICKERS[i]);double p=t==null?Double.NaN:t.getJSONArray("c").getDouble(0);
   out[i]=p>0&&Double.isFinite(p)?p:Double.NaN;
  }
  return out;
 }
 static class Perp {
  final double hourlyFunding,openInterestUsd,basisPct;
  Perp(double f,double oi,double b){hourlyFunding=f;openInterestUsd=oi;basisPct=b;}
 }
 /** One entry per coin; null where Kraken Futures has no usable, active perpetual. */
 static Perp[] perps() throws IOException,JSONException{
  JSONArray rows=new JSONObject(get("https://futures.kraken.com/derivatives/api/v3/tickers")).getJSONArray("tickers");
  Perp[] out=new Perp[COINS.length];
  for(int i=0;i<rows.length();i++){
   JSONObject t=rows.getJSONObject(i);
   for(int k=0;k<PAIRS.length;k++)if(("PF_"+PAIRS[k]).equals(t.optString("symbol"))&&!t.optBoolean("suspended")){
    double f=t.optDouble("relativeFundingRate"),mark=t.optDouble("markPrice"),index=t.optDouble("indexPrice"),oi=t.optDouble("openInterest");
    if(Double.isFinite(f)&&mark>0&&index>0&&oi>=0)out[k]=new Perp(f,oi*mark,100*(mark/index-1));
   }
  }
  return out;
 }
 static LagRisk lagRisk(Context c) throws IOException,JSONException{
  String raw=get("https://mdbinyameen.github.io/QuantSignalDesk/data/engine2.json");LagRisk r=parseLagRisk(raw);
  prefs(c).edit().putString("engine2",raw).remove("lag_risk").apply();return r;
 }
 static LagRisk savedLagRisk(Context c){try{return parseLagRisk(prefs(c).getString("engine2",""));}catch(JSONException e){return null;}}
 private static LagRisk parseLagRisk(String raw) throws JSONException{
  JSONObject j=new JSONObject(raw),tested=j.getJSONObject("tested"),live=j.getJSONObject("scorecard");LagRisk r=new LagRisk();
  try{r.from=LagRisk.time(j.getString("from"));r.to=LagRisk.time(j.getString("to"));}catch(java.time.format.DateTimeParseException e){throw new JSONException("Invalid time");}
  r.base=j.getDouble("base");strings(j.getJSONArray("labels"),r.labels);
  r.testedDays=tested.getInt("days");r.testedLagged=tested.getDouble("flagged_lagged_pct");r.testedT=tested.getDouble("t");
  r.liveDays=live.getInt("days");r.liveLagged=live.optDouble("flagged_lagged_pct");r.liveT=live.optDouble("t");r.brier=live.optDouble("brier");
  r.firstLagged=j.getJSONObject("first_engine").optDouble("flagged_lagged_pct");
  JSONArray rows=j.getJSONArray("coins");
  for(int i=0;i<rows.length();i++){
   JSONObject x=rows.getJSONObject(i);JSONArray part=x.getJSONArray("part");LagRisk.Coin coin=new LagRisk.Coin();
   if(part.length()!=r.labels.size())throw new JSONException("Incomplete call");
   coin.symbol=x.getString("symbol");coin.fifth=x.getInt("fifth");coin.lag=x.getDouble("lag");coin.part=new double[part.length()];
   for(int k=0;k<coin.part.length;k++)coin.part[k]=part.getDouble(k);
   strings(x.getJSONArray("down"),coin.down);strings(x.getJSONArray("up"),coin.up);
   r.coins.add(coin);
  }
  if(r.coins.isEmpty())throw new JSONException("No coins returned");
  return r;
 }
 private static void strings(JSONArray from,List<String> to) throws JSONException{for(int i=0;i<from.length();i++)to.add(from.getString(i));}
 private static final String[] GECKO={"bitcoin","ethereum","solana","ripple","cardano","chainlink","dogecoin","avalanche-2","bittensor","hyperliquid","pump-fun"};
 /** One entry per coin, null where CoinGecko returns nothing. On-chain value covers only some coins. */
 static DeepDive[] deepDives() throws IOException,JSONException{
  JSONArray rows=new JSONArray(get("https://api.coingecko.com/api/v3/coins/markets?vs_currency=usd&ids="+String.join(",",GECKO)));
  DeepDive[] out=new DeepDive[COINS.length];
  for(int i=0;i<rows.length();i++){
   JSONObject x=rows.getJSONObject(i);int k=Arrays.asList(GECKO).indexOf(x.getString("id"));if(k<0)continue;
   DeepDive d=out[k]=new DeepDive();d.cap=x.optDouble("market_cap");d.volume=x.optDouble("total_volume");d.circulating=x.optDouble("circulating_supply");
   d.limit=x.isNull("max_supply")?x.optDouble("total_supply"):x.optDouble("max_supply");d.fromPeak=x.optDouble("ath_change_percentage");
  }
  try{
   String since=java.time.LocalDate.now(java.time.ZoneOffset.UTC).minusDays(4).toString();
   JSONArray chain=new JSONObject(get("https://community-api.coinmetrics.io/v4/timeseries/asset-metrics?assets=btc,eth,xrp,ada,link,doge&metrics=CapMVRVCur&frequency=1d&page_size=100&start_time="+since)).getJSONArray("data");
   for(int i=0;i<chain.length();i++){
    JSONObject x=chain.getJSONObject(i);int k=Arrays.asList(COINS).indexOf(x.getString("asset").toUpperCase(Locale.ROOT));
    if(k>=0&&out[k]!=null&&!x.isNull("CapMVRVCur"))out[k].mvrv=x.getDouble("CapMVRVCur");
   }
  }catch(IOException|JSONException e){
   // The supply facts are still useful. The screen shows on-chain value as unavailable.
  }
  return out;
 }
 /** The last scan is saved so that reopening the app does not use up CoinGecko's free request limit. */
 static void saveMovers(Context c,Movers.Ranking r,long time) throws JSONException{
  JSONArray rows=new JSONArray();
  for(Movers.Coin m:r.gainers)rows.put(new JSONArray().put(m.symbol).put(m.name).put(m.price).put(m.change).put(m.volume).put(m.cap));
  JSONObject j=new JSONObject().put("time",time).put("scanned",r.scanned).put("unlisted",r.unlisted).put("mismatched",r.mismatched).put("small",r.small).put("passed",r.passed).put("gainers",rows);
  prefs(c).edit().putString("movers",j.toString()).apply();
 }
 static long moversTime(Context c){try{return new JSONObject(prefs(c).getString("movers","{}")).optLong("time");}catch(JSONException e){return 0;}}
 static Movers.Ranking savedMovers(Context c){
  try{
   JSONObject j=new JSONObject(prefs(c).getString("movers",""));Movers.Ranking r=new Movers.Ranking();
   r.scanned=j.getInt("scanned");r.unlisted=j.getInt("unlisted");r.mismatched=j.getInt("mismatched");r.small=j.getInt("small");r.passed=j.getInt("passed");
   JSONArray rows=j.getJSONArray("gainers");
   for(int i=0;i<rows.length();i++){JSONArray m=rows.getJSONArray(i);r.gainers.add(new Movers.Coin(m.getString(0),m.getString(1),m.getDouble(2),m.getDouble(3),m.getDouble(4),m.getDouble(5)));}
   return r;
  }catch(JSONException e){return null;}
 }
 /** Any failed request fails the scan, because a partial ranking would look complete. */
 static Movers.Ranking movers() throws IOException,JSONException{
  Map<String,Movers.Listing> listed=new HashMap<>();
  JSONObject pairs=kraken("AssetPairs"),tickers=kraken("Ticker");
  for(Iterator<String> keys=pairs.keys();keys.hasNext();){
   String k=keys.next();JSONObject pair=pairs.getJSONObject(k),t=tickers.optJSONObject(k);
   if(t==null||!"ZUSD".equals(pair.optString("quote"))||!"online".equals(pair.optString("status")))continue;
   String symbol=pair.getString("wsname").split("/")[0].toUpperCase(Locale.ROOT);
   if(symbol.equals("XBT"))symbol="BTC";else if(symbol.equals("XDG"))symbol="DOGE";
   listed.put(symbol,new Movers.Listing(t.getJSONArray("c").getDouble(0),t.getJSONArray("v").getDouble(1)*t.getJSONArray("p").getDouble(1)));
  }
  List<Movers.Coin> coins=new ArrayList<>();
  for(int page=1;page<=4;page++){
   JSONArray rows=new JSONArray(get("https://api.coingecko.com/api/v3/coins/markets?vs_currency=usd&order=volume_desc&per_page=250&page="+page));
   if(rows.length()==0)throw new JSONException("No coins returned");
   for(int i=0;i<rows.length();i++){
    JSONObject c=rows.getJSONObject(i);
    coins.add(new Movers.Coin(c.getString("symbol"),c.getString("name"),c.optDouble("current_price"),c.optDouble("price_change_percentage_24h"),c.optDouble("total_volume"),c.optDouble("market_cap")));
   }
  }
  return Movers.rank(coins,listed);
 }
 private static JSONObject kraken(String endpoint) throws IOException,JSONException{
  JSONObject j=new JSONObject(get("https://api.kraken.com/0/public/"+endpoint,2_000_000));
  if(j.getJSONArray("error").length()>0)throw new JSONException("Exchange returned an error");
  return j.getJSONObject("result");
 }
 private static String get(String address) throws IOException{return get(address,320_000);}
 static String get(String address,int limit) throws IOException{
  long start=android.os.SystemClock.elapsedRealtime();
  HttpsURLConnection h=(HttpsURLConnection)new URL(address).openConnection();
  h.setConnectTimeout(2800); h.setReadTimeout(2800); h.setInstanceFollowRedirects(false);
  h.setRequestProperty("Accept","application/json");
  try{
   if(h.getResponseCode()!=200)throw new IOException("Market feed offline");
   ByteArrayOutputStream bytes=new ByteArrayOutputStream();
   try(InputStream in=h.getInputStream()){
    byte[] block=new byte[4096];for(int n;(n=in.read(block))!=-1;){
     if(bytes.size()+n>limit||android.os.SystemClock.elapsedRealtime()-start>6500)throw new IOException("Market response too large or too slow");
     bytes.write(block,0,n);
    }
   }
   return new String(bytes.toByteArray(),StandardCharsets.UTF_8);
  }finally{h.disconnect();}
 }
}
