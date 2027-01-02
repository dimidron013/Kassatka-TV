package tv.nature.home;

import android.database.sqlite.SQLiteDatabase;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;

import tv.nature.home.IptvGuide.Code;
import tv.nature.home.IptvGuide.Problem;

import static tv.nature.home.IptvCatalog.get;
import static tv.nature.home.IptvCatalog.put;

/** Validators are opaque. Replay them only to the same validated, non-redirecting resource. */
final class IptvResource {
    final String key,address,previous,etag,modified;
    final int shift;
    private final boolean present;
    private String nextEtag="",nextModified="";

    static final class Reply extends FilterInputStream {
        final boolean unchanged;
        final String etag,modified;
        private final MediaResponse response;
        Reply(InputStream input,String etag,String modified) {this(input,etag,modified,null);}
        Reply(InputStream input,String etag,String modified,MediaResponse response) {
            super(input);
            this.response=response;
            unchanged=input==null;
            this.etag=clean(etag);
            this.modified=clean(modified);
        }
        @Override public void close() throws IOException {
            try {if(in!=null) super.close();}
            finally {if(response!=null) response.close();}
        }
    }

    private static String clean(String value) {
        if(value==null || value.length()>512) return "";
        for(int i=0;i<value.length();i++) if(value.charAt(i)<32 || value.charAt(i)>126) return "";
        return value;
    }

    static Reply fetch(String url,String etag,String modified) throws IOException {
        URI uri=URI.create(url);
        String origin=uri.getScheme()+"://"+uri.getRawAuthority();
        List<String> headers=new ArrayList<>(4);
        if(!etag.isEmpty()) {headers.add("If-None-Match");headers.add(etag);}
        if(!modified.isEmpty()) {headers.add("If-Modified-Since");headers.add(modified);}
        MediaResponse response=MediaResponse.open(origin,url,null,6000,10000,headers.toArray(new String[0]));
        if(response.status==304 || response.status==200 && response.stream!=null)
            return new Reply(response.status==304?null:response.stream,response.etag,response.lastModified,response);
        response.close();
        throw new Problem(IptvHealth.httpFailure(response.status));
    }

    IptvResource(SQLiteDatabase db,boolean guide,String address,long now) {
        key=guide?"guide":"playlist";
        this.address=address;
        previous=get(db,key);
        shift=guide && previous.equals(address)?(int)IptvGuide.number(db,"guide_shift"):0;
        present=!address.isEmpty() && previous.equals(address) &&
                IptvRatings.id(address).equals(get(db,key+"_address")) &&
                (guide?IptvGuide.exists(db):android.database.DatabaseUtils.queryNumEntries(db,"channels","owner='primary'",null)>0);
        etag=present?clean(get(db,key+"_etag")):"";
        modified=present?clean(get(db,key+"_modified")):"";
        put(db,key+"_checked",Long.toString(now));
    }

    Reply request(IptvStore.Download source) throws IOException {
        Reply input=source.request(address,etag,modified);
        if(input.unchanged && !present) {
            input.close();
            input=source.request(address,"","");
            if(input.unchanged) {
                input.close();
                throw new Problem(Code.EMPTY);
            }
        }
        nextEtag=input.unchanged && input.etag.isEmpty()?etag:input.etag;
        nextModified=input.unchanged && input.modified.isEmpty()?modified:input.modified;
        return input;
    }

    void success(SQLiteDatabase db,long now) {
        put(db,key+"_success",Long.toString(now));
        put(db,key+"_address",IptvRatings.id(address));
        put(db,key+"_etag",nextEtag);
        put(db,key+"_modified",nextModified);
    }
}
