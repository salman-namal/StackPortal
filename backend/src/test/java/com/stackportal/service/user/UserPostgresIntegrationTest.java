package com.stackportal.service.user;

import com.stackportal.dto.request.user.CreateUserRequest;
import com.stackportal.dto.request.user.UpdateUserRequest;
import com.stackportal.entity.tenant.User;
import com.stackportal.repository.tenant.RoleRepository;
import com.stackportal.repository.tenant.UserRepository;
import com.stackportal.repository.tenant.RefreshTokenRepository;
import com.stackportal.service.auth.EmailService;
import com.stackportal.tenant.context.TenantContext;
import jakarta.persistence.EntityManagerFactory;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.transaction.support.TransactionTemplate;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@EnabledIfEnvironmentVariable(named="PO_TEST_URL",matches=".+")
class UserPostgresIntegrationTest {
 @Test void userOperationsRespectTenantSchemaAndPreserveAccounts() {
  String url=System.getenv("PO_TEST_URL"),username=System.getenv("PO_TEST_USER"),password=System.getenv("PO_TEST_PASSWORD");
  String schema="user_test_"+UUID.randomUUID().toString().replace("-","");var admin=new JdbcTemplate(new DriverManagerDataSource(url,username,password));admin.execute("CREATE SCHEMA "+schema);
  LocalContainerEntityManagerFactoryBean factory=null;
  try {
   var source=new DriverManagerDataSource(url+(url.contains("?")?"&":"?")+"currentSchema="+schema,username,password);
   Flyway.configure().dataSource(source).schemas(schema).defaultSchema(schema).locations("classpath:db/migration/tenant").load().migrate();
   var db=new JdbcTemplate(source);db.update("INSERT INTO users(name,email,username,password,active,email_verified) VALUES('Admin','admin@example.test','admin','hash',true,true)");db.update("INSERT INTO user_roles(user_id,role_id) SELECT u.id,r.id FROM users u,roles r WHERE u.email='admin@example.test' AND r.role_name='ADMIN'");
   factory=new LocalContainerEntityManagerFactoryBean();factory.setDataSource(source);factory.setPackagesToScan("com.stackportal.entity.tenant");factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto","none"));factory.afterPropertiesSet();
   EntityManagerFactory emf=factory.getObject();var repoFactory=new JpaRepositoryFactory(SharedEntityManagerCreator.createSharedEntityManager(emf));var users=repoFactory.getRepository(UserRepository.class);var roles=repoFactory.getRepository(RoleRepository.class);var tokens=repoFactory.getRepository(RefreshTokenRepository.class);
   var tx=new TransactionTemplate(new JpaTransactionManager(emf));var mail=mock(EmailService.class);var tenants=mock(com.stackportal.repository.master.TenantRepository.class);var tenant=new com.stackportal.entity.master.Tenant();tenant.setCode("test-tenant");when(tenants.findById(123L)).thenReturn(java.util.Optional.of(tenant));var urls=mock(com.stackportal.service.platform.TenantLoginUrlService.class);when(urls.loginUrl("test-tenant")).thenReturn("http://test-tenant.localhost:4200/auth/login");var service=new UserService(users,roles,new BCryptPasswordEncoder(),mail,tokens,tenants,urls);TenantContext.setTenantId(123L);
   User actor=tx.execute(s->users.findByEmail("admin@example.test").orElseThrow());SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(actor,"",actor.getAuthorities()));
   var create=new CreateUserRequest();create.setName("Test Person");create.setUsername("person");create.setEmail("person@example.test");create.setPassword("Password1");create.setRoles(Set.of("USER"));
   var created=tx.execute(s->service.createUser(create).getData());assertThat(created.getUsername()).isEqualTo("person");assertThat(created.getRoles()).containsExactly("USER");verify(mail).sendNewUserNotice("person@example.test","Test Person","person","http://test-tenant.localhost:4200/auth/login");
   assertThat(db.queryForObject("SELECT password FROM users WHERE id=?",String.class,created.getId())).isNotEqualTo("Password1");
   var update=new UpdateUserRequest();update.setName("Updated Person");update.setUsername("person");update.setEmail("person@example.test");update.setRoles(Set.of("USER"));update.setPhone("12345");
   assertThat(tx.execute(s->service.updateUser(created.getId(),update).getData()).getPhone()).isEqualTo("12345");
   assertThat(tx.execute(s->service.listUsers(0,10,"person","createdAt","desc",true,null,"USER").getData()).getTotalElements()).isEqualTo(1);
   User employee=tx.execute(s->users.findById(created.getId()).orElseThrow());SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(employee,"",employee.getAuthorities()));
   tx.executeWithoutResult(s->service.updateMyProfile("Own Profile","Own","Profile","123","Address"));
   assertThat(db.queryForObject("SELECT name FROM users WHERE id=?",String.class,created.getId())).isEqualTo("Own Profile");
   try{var image=new java.awt.image.BufferedImage(1,1,java.awt.image.BufferedImage.TYPE_INT_RGB);var bytes=new java.io.ByteArrayOutputStream();javax.imageio.ImageIO.write(image,"png",bytes);var file=new org.springframework.mock.web.MockMultipartFile("file","profile.png","image/png",bytes.toByteArray());tx.executeWithoutResult(s->service.updateMyPicture(file));assertThat(db.queryForObject("SELECT octet_length(profile_picture) FROM users WHERE id=?",Integer.class,created.getId())).isGreaterThan(0);assertThat(tx.execute(s->service.myPicture()).getHeaders().getContentType().toString()).isEqualTo("image/png");}catch(java.io.IOException ex){throw new AssertionError(ex);}
   db.update("INSERT INTO refresh_tokens(token,user_id,expires_at,revoked) VALUES('test-refresh',?,now()+interval '1 day',false)",created.getId());
   tx.executeWithoutResult(s->service.changeMyPassword("Password1","NewPassword2"));
   assertThat(db.queryForObject("SELECT credential_version FROM users WHERE id=?",Long.class,created.getId())).isEqualTo(1);
   assertThat(db.queryForObject("SELECT count(*) FROM refresh_tokens WHERE user_id=?",Integer.class,created.getId())).isZero();
   SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(actor,"",actor.getAuthorities()));
   tx.executeWithoutResult(s->service.deleteUser(created.getId()));assertThat(db.queryForObject("SELECT active FROM users WHERE id=?",Boolean.class,created.getId())).isFalse();assertThat(db.queryForObject("SELECT count(*) FROM users WHERE id=?",Integer.class,created.getId())).isEqualTo(1);
   db.update("INSERT INTO users(name,email,username,password,active,email_verified) VALUES('Admin Two','admin2@example.test','admin2','hash',true,true)");db.update("INSERT INTO user_roles(user_id,role_id) SELECT u.id,r.id FROM users u,roles r WHERE u.email='admin2@example.test' AND r.role_name='ADMIN'");
   long first=actor.getId(),second=db.queryForObject("SELECT id FROM users WHERE email='admin2@example.test'",Long.class);var barrier=new java.util.concurrent.CyclicBarrier(2);var pool=java.util.concurrent.Executors.newFixedThreadPool(2);
   try {java.util.function.BiFunction<Long,Long,java.util.concurrent.Callable<Boolean>> task=(acting,target)->()->{TenantContext.setTenantId(123L);try{return tx.execute(status->{var principal=users.findById(acting).orElseThrow();SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(principal,"",principal.getAuthorities()));try{barrier.await(10,java.util.concurrent.TimeUnit.SECONDS);}catch(Exception ex){throw new IllegalStateException(ex);}service.setActive(target,false);return true;});}catch(com.stackportal.common.exception.ApiException ex){return false;}finally{SecurityContextHolder.clearContext();TenantContext.clear();}};
    var a=pool.submit(task.apply(first,second));var b=pool.submit(task.apply(second,first));assertThat(java.util.List.of(a.get(15,java.util.concurrent.TimeUnit.SECONDS),b.get(15,java.util.concurrent.TimeUnit.SECONDS))).containsExactlyInAnyOrder(true,false);
   }catch(Exception ex){throw new AssertionError(ex);}finally{pool.shutdownNow();}
   assertThat(db.queryForObject("SELECT count(*) FROM users u JOIN user_roles ur ON ur.user_id=u.id JOIN roles r ON r.id=ur.role_id WHERE r.role_name='ADMIN' AND u.active AND u.email_verified",Integer.class)).isEqualTo(1);
  } finally {SecurityContextHolder.clearContext();TenantContext.clear();if(factory!=null)factory.destroy();admin.execute("DROP SCHEMA "+schema+" CASCADE");}
 }
}
