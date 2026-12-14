package kg.inai.hackathon.controller;

import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;

import java.util.UUID;

@ControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(AccessDeniedException.class)
    @ResponseStatus(HttpStatus.FORBIDDEN)
    public String handleAccessDenied(AccessDeniedException ex, Model model) {
        model.addAttribute("errorTitle", "Доступ запрещён (403)");
        model.addAttribute("errorMessage", ex.getMessage() != null ? ex.getMessage() : "У вас недостаточно прав для выполнения этого действия.");
        return "error/error";
    }

    @ExceptionHandler(Exception.class)
    @ResponseStatus(HttpStatus.INTERNAL_SERVER_ERROR)
    public String handleGeneral(Exception ex, HttpServletRequest request, Model model) {
        String reqId = UUID.randomUUID().toString().substring(0, 8);
        log.error("Unhandled error [requestId={}] at {}: {}", reqId, request.getRequestURI(), ex.getMessage(), ex);
        model.addAttribute("errorTitle", "Произошла ошибка");
        model.addAttribute("errorMessage", "Обратитесь в службу поддержки и укажите код запроса: " + reqId);
        return "error/error";
    }
}
