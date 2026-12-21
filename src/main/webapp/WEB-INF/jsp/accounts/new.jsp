<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="form" uri="http://www.springframework.org/tags/form" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:url var="createUrl" value="/accounts" />
<c:url var="homeUrl" value="/" />
<!DOCTYPE html>
<html lang="en">
<head><meta charset="UTF-8"><title>Open account</title></head>
<body>
<h1>Open account</h1>
<c:if test="${not empty formError}"><p role="alert"><c:out value="${formError}" /></p></c:if>
<form:form method="post" action="${createUrl}" modelAttribute="accountForm">
    <label>Customer ID <form:input path="customerId" type="number" min="1" required="required" /></label>
    <form:errors path="customerId" />
    <label>Account type
        <form:select path="type" required="required">
            <form:option value="" label="Select account type" />
            <form:options items="${accountTypes}" />
        </form:select>
    </label>
    <form:errors path="type" />
    <p>Accounts use the system-wide currency and start with a zero balance.</p>
    <button type="submit">Open account</button>
</form:form>
<a href="${homeUrl}">Home</a>
</body>
</html>
