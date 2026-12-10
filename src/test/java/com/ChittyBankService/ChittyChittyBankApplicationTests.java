package com.ChittyBankService;

import com.ChittyBankService.Repository.BankRepo;
import com.ChittyBankService.Repository.TickerRepo;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.EmbeddedDatabaseConnection;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static java.util.concurrent.TimeUnit.SECONDS;

import static org.hamcrest.Matchers.hasSize;
import static org.junit.Assert.assertEquals;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@RunWith(SpringRunner.class)
@SpringBootTest(classes = ChittyChittyBankApplication.class)
@AutoConfigureMockMvc
@AutoConfigureTestDatabase(connection = EmbeddedDatabaseConnection.H2)
@ActiveProfiles("server")
@TestPropertySource(properties = {
        "spring.jpa.properties.hibernate.dialect=org.hibernate.dialect.H2Dialect",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.jpa.show-sql=false"
})
public class ChittyChittyBankApplicationTests {

    @Autowired private MockMvc mvc;
    @Autowired private BankRepo banks;
    @Autowired private TickerRepo tickers;

    @Test
    public void concurrentFirstBankRequestsCreateOneBankAndOneTicker() throws Exception {
        assertEquals(0, banks.count());
        assertEquals(0, tickers.count());

        CyclicBarrier start = new CyclicBarrier(2);
        Callable<ResultActions> request = () -> {
            start.await(10, SECONDS);
            return requestBank();
        };
        ExecutorService callers = Executors.newFixedThreadPool(2);
        try {
            Future<ResultActions> first = callers.submit(request);
            Future<ResultActions> second = callers.submit(request);
            ResultActions firstResponse = first.get(30, SECONDS);
            ResultActions secondResponse = second.get(30, SECONDS);

            assertEquals(1, banks.count());
            int bankId = banks.findAll().get(0).getId();
            firstResponse.andExpect(jsonPath("$.id").value(bankId));
            secondResponse.andExpect(jsonPath("$.id").value(bankId));
            requestBank().andExpect(jsonPath("$.id").value(bankId));
        } finally {
            callers.shutdownNow();
        }

        mvc.perform(post("/ticker").contentType(APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].curreny").value("GBP"));

        assertEquals(1, banks.count());
        assertEquals(1, tickers.count());
    }

    private ResultActions requestBank() throws Exception {
        return mvc.perform(post("/bank").contentType(APPLICATION_JSON))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Chitty Chitty Bank"))
                .andExpect(jsonPath("$.branches[0].employees[0].name").value("LaRevar"));
    }

}
