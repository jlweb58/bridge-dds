package com.webber.bridge_dds.openinglead;

import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
@CrossOrigin(origins = {"http://localhost:4201", "https://bridge.johnwebber.de"},
        allowedHeaders = "*",
        methods = {org.springframework.web.bind.annotation.RequestMethod.POST,
                org.springframework.web.bind.annotation.RequestMethod.OPTIONS}
)
public class OpeningLeadController {

    private final OpeningLeadService openingLeadService;

    public OpeningLeadController(OpeningLeadService openingLeadService) {
        this.openingLeadService = openingLeadService;
    }

    @PostMapping("/dds/opening-lead")
    public OpeningLeadResponse simulate(@RequestBody OpeningLeadRequest request) {
        return openingLeadService.simulate(request);
    }
}
