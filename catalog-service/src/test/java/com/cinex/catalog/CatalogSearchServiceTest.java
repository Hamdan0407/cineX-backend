package com.cinex.catalog;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class CatalogSearchServiceTest {
 private final CatalogRepository repo=mock(CatalogRepository.class);
 private final ObjectMapper json=new ObjectMapper();
 @Test void disabledOpenSearchUsesPostgresWithFiltersAndPaging(){
  var rows=List.<Map<String,Object>>of(Map.of("id",1,"title","Dune"));when(repo.search("Dune","Sci-Fi","en")).thenReturn(rows);
  var service=new CatalogSearchService(repo,json,false,"http://127.0.0.1:1","cinex-movies","","");
  assertEquals(rows,service.search("Dune","Sci-Fi","en",0,10));verify(repo).search("Dune","Sci-Fi","en");
 }
 @Test void unavailableOpenSearchFallsBackToPostgres(){
  var rows=List.<Map<String,Object>>of(Map.of("id",2,"title","Arrival"));when(repo.search("Arrival",null,null)).thenReturn(rows);
  var service=new CatalogSearchService(repo,json,true,"http://127.0.0.1:1","cinex-movies","","");
  assertEquals(rows,service.search("Arrival",null,null,0,10));verify(repo).search("Arrival",null,null);
 }
 @Test void reportsOptionalIndexAndFallback(){
  var service=new CatalogSearchService(repo,json,false,"http://127.0.0.1:1","cinex-movies","","");
  assertEquals(Map.of("enabled",false,"alias","cinex-movies","postgresFallback",true),service.status());
 }
}
