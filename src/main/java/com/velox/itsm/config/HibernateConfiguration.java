package com.velox.itsm.config;

import java.util.Properties;
import javax.sql.DataSource;

import org.hibernate.SessionFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.orm.hibernate5.HibernateTransactionManager;
import org.springframework.orm.hibernate5.LocalSessionFactoryBean;
import org.springframework.transaction.annotation.EnableTransactionManagement;

import com.velox.itsm.ATM.ApplicationPropertyReader;

@Configuration
@EnableTransactionManagement
public class HibernateConfiguration {

    @Autowired
    private Environment environment;

    // Mapping entity classes for table creation and SessionFactory initialization
    @Bean
    @Primary
    public LocalSessionFactoryBean sessionFactory() {
        LocalSessionFactoryBean sessionFactory = new LocalSessionFactoryBean();
        sessionFactory.setDataSource(dataSource());
        sessionFactory.setPackagesToScan("com.velox.itsm.model");
        sessionFactory.setHibernateProperties(hibernateProperties());
        setProperties();
        return sessionFactory;
    }

    // Database DataSource configuration (supports both spring.datasource.* and jdbc.*)
    @Bean
    @Primary
    public DataSource dataSource() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource();
        String driver = environment.getProperty("spring.datasource.driver-class-name",
                environment.getProperty("jdbc.driverClassName", "com.mysql.cj.jdbc.Driver"));
        String url = environment.getProperty("spring.datasource.url",
                environment.getProperty("jdbc.url", "jdbc:mysql://localhost:3306/scm"));
        String username = environment.getProperty("spring.datasource.username",
                environment.getProperty("jdbc.username", "scm_user"));
        String password = environment.getProperty("spring.datasource.password",
                environment.getProperty("jdbc.password", ""));

        dataSource.setDriverClassName(driver);
        dataSource.setUrl(url);
        dataSource.setUsername(username);
        dataSource.setPassword(password);
        return dataSource;
    }

    private Properties hibernateProperties() {
        Properties properties = new Properties();
        properties.put("hibernate.dialect", environment.getProperty("hibernate.dialect", "org.hibernate.dialect.MySQL5Dialect"));
        properties.put("hibernate.hbm2ddl.auto", environment.getProperty("spring.jpa.hibernate.ddl-auto", "none"));
        properties.put("hibernate.show_sql", environment.getProperty("hibernate.show_sql", "false"));
        properties.put("hibernate.format_sql", environment.getProperty("hibernate.format_sql", "false"));

        // Connection pooling properties (c3p0)
        if (environment.containsProperty("hibernate.c3p0.min_size")) {
            properties.put("hibernate.c3p0.min_size", environment.getProperty("hibernate.c3p0.min_size"));
        }
        if (environment.containsProperty("hibernate.c3p0.max_size")) {
            properties.put("hibernate.c3p0.max_size", environment.getProperty("hibernate.c3p0.max_size"));
        }
        if (environment.containsProperty("hibernate.c3p0.timeout")) {
            properties.put("hibernate.c3p0.timeout", environment.getProperty("hibernate.c3p0.timeout"));
        }
        if (environment.containsProperty("hibernate.c3p0.max_statements")) {
            properties.put("hibernate.c3p0.max_statements", environment.getProperty("hibernate.c3p0.max_statements"));
        }
        if (environment.containsProperty("hibernate.c3p0.idle_test_period")) {
            properties.put("hibernate.c3p0.idle_test_period", environment.getProperty("hibernate.c3p0.idle_test_period"));
        }

        return properties;
    }

    @Bean
    @Primary
    @Autowired
    public HibernateTransactionManager transactionManager(SessionFactory s) {
        HibernateTransactionManager txManager = new HibernateTransactionManager();
        txManager.setSessionFactory(s);
        return txManager;
    }

    @Bean
    public String setProperties() {
        String qrCode = environment.getProperty("QR_Code_Path");
        if (qrCode != null && !qrCode.isEmpty()) {
            ApplicationPropertyReader.QR_Code_Path = qrCode;
        }
        return "";
    }
}
