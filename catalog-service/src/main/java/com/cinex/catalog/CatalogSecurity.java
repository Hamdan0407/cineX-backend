package com.cinex.catalog;
import java.util.*;
import org.springframework.context.annotation.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.core.*;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.http.HttpMethod;
import jakarta.servlet.DispatcherType;
@Configuration
class CatalogSecurity {
 @Bean JwtDecoder clerkDecoder(@Value("${catalog.clerk.issuer:}") String issuer,@Value("${catalog.clerk.jwks-url:}") String jwks,@Value("${catalog.clerk.audience:}") String audience,@Value("${catalog.clerk.authorized-parties:http://localhost:5173}") String parties){
  if(issuer.isBlank()||jwks.isBlank())return token->{throw new JwtException("Clerk verification is not configured");};
  var decoder=NimbusJwtDecoder.withJwkSetUri(jwks).jwsAlgorithm(SignatureAlgorithm.RS256).build();
  var validators=new ArrayList<OAuth2TokenValidator<Jwt>>();validators.add(JwtValidators.createDefaultWithIssuer(issuer));
  validators.add(jwt->jwt.getSubject()!=null&&!jwt.getSubject().isBlank()?OAuth2TokenValidatorResult.success():invalid());
  if(!audience.isBlank())validators.add(jwt->jwt.getAudience().contains(audience)?OAuth2TokenValidatorResult.success():invalid());
  var allowed=Set.copyOf(Arrays.stream(parties.split(",")).map(String::trim).filter(s->!s.isBlank()).toList());
  if(!allowed.isEmpty())validators.add(jwt->allowed.contains(jwt.getClaimAsString("azp"))?OAuth2TokenValidatorResult.success():invalid());
  decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(validators));return decoder;
 }
 private static OAuth2TokenValidatorResult invalid(){return OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token"));}
 @Bean SecurityFilterChain security(HttpSecurity http,JwtDecoder decoder) throws Exception {
  return http.csrf(c->c.disable()).sessionManagement(s->s.sessionCreationPolicy(org.springframework.security.config.http.SessionCreationPolicy.STATELESS))
   .authorizeHttpRequests(a->a.dispatcherTypeMatchers(DispatcherType.ERROR).permitAll().requestMatchers(HttpMethod.GET,"/api/movies","/api/movies/search","/api/movies/by-tmdb/*","/api/movies/*","/api/theatres","/api/theatres/cities","/api/theatres/city/*","/api/theatres/*","/api/tmdb/**","/api/movieglu/**","/api/external/bookmyshow/movies","/api/search/movies","/api/search/autocomplete","/api/search/trending","/actuator/health","/actuator/health/**").permitAll().requestMatchers(HttpMethod.GET,"/api/admin/search/**","/actuator/prometheus").authenticated().anyRequest().denyAll())
   .oauth2ResourceServer(o->o.jwt(j->j.decoder(decoder)))
   .httpBasic(c->c.disable()).formLogin(c->c.disable()).build();
 }
}


