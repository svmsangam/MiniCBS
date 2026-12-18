<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="form" uri="http://www.springframework.org/tags/form" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:url var="updateUrl" value="/customers/${customerId}" />
<c:url var="reloadUrl" value="/customers/${customerId}/edit" />
<c:url var="detailsUrl" value="/customers/${customer.id}" />
<!DOCTYPE html>
<html lang="en">
<head><meta charset="UTF-8"><title>Edit customer</title></head>
<body>
<h1>Edit customer</h1>
<c:if test="${conflict}">
    <p role="alert">This customer was updated by another request. Your changes were not saved. Reload the current profile before editing again.</p>
    <a href="${reloadUrl}">Reload current profile</a>
</c:if>
<form:form method="post" action="${updateUrl}" modelAttribute="customerForm">
    <form:hidden path="version" />
    <label>First name <form:input path="firstName" maxlength="100" required="required" /></label><form:errors path="firstName" />
    <label>Middle name <form:input path="middleName" maxlength="100" /></label><form:errors path="middleName" />
    <label>Last name <form:input path="lastName" maxlength="100" required="required" /></label><form:errors path="lastName" />
    <label>Address <form:textarea path="address" maxlength="500" /></label><form:errors path="address" />
    <label>Email <form:input path="email" type="email" maxlength="254" /></label><form:errors path="email" />
    <label>Phone number <form:input path="phoneNumber" maxlength="32" /></label><form:errors path="phoneNumber" />
    <label>Status
        <form:select path="status">
            <form:options items="${statuses}" />
        </form:select>
    </label><form:errors path="status" />
    <button type="submit">Save</button>
</form:form>
<p>Created: <c:out value="${customer.createdAt}" /></p>
<p>Updated: <c:out value="${customer.updatedAt}" /></p>
<a href="${detailsUrl}">Cancel</a>
</body>
</html>
