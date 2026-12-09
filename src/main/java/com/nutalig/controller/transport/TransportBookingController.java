package com.nutalig.controller.transport;

import com.nutalig.controller.response.GeneralResponse;
import com.nutalig.controller.transport.request.CreateTransportBookingRequest;
import com.nutalig.controller.transport.request.RequestTransportQuoteRequest;
import com.nutalig.dto.TransportBookingDto;
import com.nutalig.dto.TransportQuoteDto;
import com.nutalig.exception.DataNotFoundException;
import com.nutalig.exception.InvalidRequestException;
import com.nutalig.service.TransportBookingService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

import static com.nutalig.constant.ResponseStatus.SUCCESS;

@RestController
@RequiredArgsConstructor
@RequestMapping("/v1/transport")
public class TransportBookingController {

    private final TransportBookingService transportBookingService;

}
