<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="form" uri="http://www.springframework.org/tags/form" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:url var="statusUrl" value="/accounts/${account.id}/status" />
<c:url var="reloadUrl" value="/accounts/${account.id}" />
<c:url var="newAccountUrl" value="/accounts/new" />
<!DOCTYPE html>
<html lang="en">
<head><meta charset="UTF-8"><title>Account details</title></head>
<body>
<h1>Account details</h1>
<c:if test="${conflict}">
    <p role="alert">The account or customer status changed before this update completed. Your status change was not saved. Reload the current account before trying again.</p>
    <a href="${reloadUrl}">Reload current account</a>
</c:if>
<c:if test="${not empty statusError}"><p role="alert"><c:out value="${statusError}" /></p></c:if>
<dl>
    <dt>Account ID</dt><dd><c:out value="${account.id}" /></dd>
    <dt>Account number</dt><dd><c:out value="${account.accountNumber}" /></dd>
    <dt>Customer ID</dt><dd><c:out value="${account.customerId}" /></dd>
    <dt>Type</dt><dd><c:out value="${account.type}" /></dd>
    <dt>Status</dt><dd><c:out value="${account.status}" /></dd>
    <dt>Balance</dt><dd><c:out value="${account.balance}" /></dd>
    <dt>Opened</dt><dd><c:out value="${account.openedAt}" /></dd>
    <dt>Updated</dt><dd><c:out value="${account.updatedAt}" /></dd>
</dl>
<form:form method="post" action="${statusUrl}" modelAttribute="statusForm">
    <form:hidden path="version" />
    <label>Status
        <form:select path="status">
            <form:options items="${statuses}" />
        </form:select>
    </label>
    <form:errors path="status" />
    <button type="submit">Update status</button>
</form:form>
<a href="${newAccountUrl}">Open another account</a>
</body>
</html>
