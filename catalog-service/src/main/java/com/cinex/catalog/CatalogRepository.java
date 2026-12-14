package com.cinex.catalog;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
@Repository
@Transactional(readOnly=true)
class CatalogRepository {
 private final JdbcTemplate jdbc; private final com.cinex.catalog.legacy.service.CatalogTrailerEnricher trailers;
 CatalogRepository(JdbcTemplate jdbc,com.cinex.catalog.legacy.service.CatalogTrailerEnricher trailers) {this.jdbc=jdbc;this.trailers=trailers;}
 // Explicit column names preserve the existing MovieResponse wire contract.
 private static final String MOVIES="select id,title,description,duration,language,genre,release_date as \"releaseDate\",poster_path as \"posterPath\",trailer_url as \"trailerUrl\",null::text as \"trailerPlaybackUrl\",null::text as \"trailerObjectKey\",movie_cast as cast,certification,status,tmdb_id as \"tmdbId\" from movies";
 List<Map<String,Object>> movies(){return jdbc.queryForList(MOVIES+" where catalog_active=true order by id").stream().map(this::movieResponse).toList();}
 Map<String,Object> movie(long id){return movieResponse(one(jdbc.queryForList(MOVIES+" where id=?",id)));}
 Map<String,Object> tmdb(long id){return movieResponse(one(jdbc.queryForList(MOVIES+" where tmdb_id=?",id)));}
 private Map<String,Object> movieResponse(Map<String,Object> row){
  if(row.get("releaseDate") instanceof java.sql.Date date) row.put("releaseDate",date.toLocalDate());
  return trailers.enrich(row);
 }
 List<Map<String,Object>> search(String title){return jdbc.queryForList(MOVIES+" where lower(title) like lower(?) escape '\\' order by id","%"+title.replace("\\","\\\\").replace("%","\\%").replace("_","\\_")+"%").stream().map(this::movieResponse).toList();}
 List<Map<String,Object>> search(String title,String genre,String language){
  StringBuilder sql=new StringBuilder(MOVIES).append(" where catalog_active=true and lower(title) like lower(?) escape '\\'");
  List<Object> args=new ArrayList<>();args.add("%"+title.replace("\\","\\\\").replace("%","\\%").replace("_","\\_")+"%");
  if(genre!=null&&!genre.isBlank()){sql.append(" and lower(coalesce(genre,'')) like lower(?)");args.add("%"+genre.trim()+"%");}
  if(language!=null&&!language.isBlank()){sql.append(" and lower(coalesce(language,'')) like lower(?)");args.add("%"+language.trim()+"%");}
  sql.append(" order by id");return jdbc.queryForList(sql.toString(),args.toArray()).stream().map(this::movieResponse).toList();
 }
 List<Map<String,Object>> moviesByIds(List<Long> ids){if(ids.isEmpty())return List.of();String marks=String.join(",",Collections.nCopies(ids.size(),"?"));return jdbc.queryForList(MOVIES+" where catalog_active=true and id in ("+marks+")",ids.toArray()).stream().map(this::movieResponse).toList();}
 String generation(){return jdbc.queryForObject("select coalesce(max(id),0)::text from catalog_migration_runs",String.class);}
 List<String> cities(){return jdbc.queryForList("select distinct city from theatres where city is not null order by city",String.class);}
 List<Map<String,Object>> allTheatres(){return jdbc.queryForList("select id,name,city,address,amenities from theatres order by id");}
 List<Map<String,Object>> theatres(String city){return jdbc.queryForList("select id,name,city,address,amenities from theatres where lower(city)=lower(?) order by id",city);}
 Map<String,Object> theatre(long id){return one(jdbc.queryForList("select id,name,city,address,amenities from theatres where id=?",id));}
 private Map<String,Object> one(List<Map<String,Object>> rows){if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Catalog resource not found");return rows.get(0);}
}




