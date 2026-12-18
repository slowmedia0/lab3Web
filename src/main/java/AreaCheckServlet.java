import jakarta.servlet.DispatcherType;
import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import repository.PointsDao;
import tools.Validator;

import java.io.IOException;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;

@WebServlet(GlobalDefs.pathService)
public class AreaCheckServlet extends HttpServlet {
    private PointsDao repository;
    private Validator validator;

    @Override
    public void init() throws ServletException {
        repository = new PointsDao(getServletContext());
        validator = new Validator();
    }

    @Override
    protected void service(HttpServletRequest req, HttpServletResponse resp) throws ServletException, IOException {
        if (req.getDispatcherType() != DispatcherType.FORWARD) {
            resp.sendError(HttpServletResponse.SC_FORBIDDEN);
            return;
        }
        super.service(req, resp);
    }

    @Override
    protected void doGet(HttpServletRequest request, HttpServletResponse response) throws ServletException, IOException {
        if (request.getParameter("clear") != null) {
            if (repository.clearPoints()) {
                sendJsonResponse(response, 200, "{\"cleared\": true}");
            } else {
                sendJsonResponse(response, 500, "{\"error\": \"Storage error!\"}");
            }
        } else if (request.getParameter("m") != null) {
            String m = request.getParameter("m");
            String c = request.getParameter("c");
            getServletContext().log(String.format("XSS audit log: m=%s, c=%s", m, c));
            sendJsonResponse(response, 200, "{\"logged\": true}");
        } else if (request.getParameter("pageNumber") != null && request.getParameter("pageSize") != null) {
            String pageNumberStr = request.getParameter("pageNumber");
            String pageSizeStr = request.getParameter("pageSize");

            boolean isValid = validator.validatePageDbNumberStr(pageNumberStr) &&
                    validator.validatePageDbSizeStr(pageSizeStr);

            if (!isValid) {
                sendJsonResponse(response, 400, "{\"validatePageParams\": false}");
                return;
            }

            int pageNumber = Integer.parseInt(pageNumberStr.trim().replace(",", "."));
            int pageSize = Integer.parseInt(pageSizeStr.trim().replace(",", "."));

            int totalPages = repository.getTotalPages(pageSize);
            String pointsJson = repository.getPointsPage(pageNumber, pageSize);

            String jsonResponse = String.format(
                    "{\"totalPages\":%d,\"points\":%s}",
                    totalPages, pointsJson
            );

            sendJsonResponse(response, 200, jsonResponse);
        } else {
            sendJsonResponse(response, 400, "{\"error\": \"Unsupported parameters\"}");
        }
    }

    @Override
    protected void doPost(HttpServletRequest request, HttpServletResponse response)
            throws ServletException, IOException {

        if (request.getParameter("comment") != null) {
            if (repository.insertComment(request.getParameter("comment"))) {
                response.sendRedirect(request.getContextPath() + "/search");
            } else {
                sendHtmlResponse(response, "", "", "", "Ошибка сохранения комментария");
            }
            return;
        }

        boolean ajax = "XMLHttpRequest".equals(request.getHeader("X-Requested-With"));

        String xStr = request.getParameter("x");
        String yStr = request.getParameter("y");
        String rStr = request.getParameter("r");

        if (xStr == null || yStr == null || rStr == null) {
            if (ajax) {
                sendJsonResponse(response, 400,
                        "{\"error\":\"x, y and r are required\"}");
            } else {
                sendHtmlResponse(response, xStr, yStr, rStr, "Не все параметры переданы");
            }
            return;
        }

        long startTime = System.nanoTime();

        boolean isValid = validator.validateX(xStr)
                && validator.validateY(yStr)
                && validator.validateR(rStr);

        String currentTime = LocalDateTime.now()
                .truncatedTo(ChronoUnit.SECONDS).toString();

        if (!isValid) {
            long executionTime = System.nanoTime() - startTime;
            repository.insertFailedAttempt(xStr, yStr, rStr);

            if (ajax) {
                String jsonResponse = String.format(
                        "{\"validatePoint\":false,\"popadanie\":false,\"currentTime\":\"%s\",\"executionTime\":\"%d ns\"}",
                        currentTime, executionTime
                );
                sendJsonResponse(response, 400, jsonResponse);
            } else {
                sendHtmlResponse(response, xStr, yStr, rStr,
                        "Некорректные параметры");
            }
            return;
        }

        double x = Double.parseDouble(xStr.trim().replace(",", "."));
        double y = Double.parseDouble(yStr.trim().replace(",", "."));
        int r = Integer.parseInt(rStr.trim());

        boolean isHit = checkArea(x, y, r);
        long executionTime = System.nanoTime() - startTime;

        if (!repository.insertPoint(x, y, r, isHit, executionTime)) {
            if (ajax) {
                sendJsonResponse(response, 500,
                        "{\"error\":\"Storage error!\"}");
            } else {
                sendHtmlResponse(response, xStr, yStr, rStr,
                        "Ошибка сохранения результата");
            }
            return;
        }

        if (ajax) {
            String jsonResponse = String.format(
                    "{\"validatePoint\":true,\"popadanie\":%b,\"currentTime\":\"%s\",\"executionTime\":\"%d ns\"}",
                    isHit, currentTime, executionTime
            );
            sendJsonResponse(response, 200, jsonResponse);
        } else {
            sendHtmlResponse(response, xStr, yStr, rStr,
                    isHit ? "Попадание" : "Промах");
        }
    }

    private void sendJsonResponse(HttpServletResponse response, int status, String json) throws IOException {
        response.setStatus(status);
        response.setContentType("application/json");
        response.setCharacterEncoding("UTF-8");
        response.getWriter().write(json);
    }

    private void sendHtmlResponse(HttpServletResponse response,
                                  String x, String y, String r,
                                  String result) throws IOException {

        response.setContentType("text/html");
        response.setCharacterEncoding("UTF-8");

        String html = """
            <!DOCTYPE html>
            <html>
            <head>
                <meta charset="UTF-8">
                <title>Результат проверки</title>
            </head>
            <body>
                <h2>Результат проверки точки</h2>
                <table border="1">
                    <tr>
                        <th>X</th>
                        <th>Y</th>
                        <th>R</th>
                    </tr>
                    <tr>
                        <td>%s</td>
                        <td>%s</td>
                        <td>%s</td>
                    </tr>
                </table>
                <h3>Результат: %s</h3>
                <a href="%s">Вернуться к форме</a>
            </body>
            </html>
            """.formatted(
                escapeHtml(x),
                escapeHtml(y),
                escapeHtml(r),
                escapeHtml(result),
                requestContextPath()
        );

        response.getWriter().write(html);
    }

    private String requestContextPath() {
        return getServletContext().getContextPath() + GlobalDefs.pathController;
    }

    private String escapeHtml(String value) {
        if (value == null) return "";
        return value.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")
                .replace("'", "&#39;");
    }

    private static boolean checkArea(double x, double y, double r) {
        if (x >= 0 && x <= r / 2 && y >= 0 && y <= r) {
            return true;
        }
        if (x >= 0 && y <= 0 && (Math.pow(x, 2) + Math.pow(y, 2) <= Math.pow(r / 2, 2))) {
            return true;
        }
        if (x >= -r && x <= 0 && y >= 0 && y <= r && y <= (x + r)) {
            return true;
        }
        return false;
    }
}
