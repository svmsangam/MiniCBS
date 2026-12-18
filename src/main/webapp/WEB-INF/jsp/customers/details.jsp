<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:url var="editUrl" value="/customers/${customer.id}/edit" />
<!DOCTYPE html>
<html lang="en">
<head><meta charset="UTF-8"><title>Customer details</title></head>
<body>
<h1>Customer details</h1>
<dl>
    <dt>Customer ID</dt><dd><c:out value="${customer.id}" /></dd>
    <dt>First name</dt><dd><c:out value="${customer.firstName}" /></dd>
    <dt>Middle name</dt><dd><c:out value="${customer.middleName}" /></dd>
    <dt>Last name</dt><dd><c:out value="${customer.lastName}" /></dd>
    <dt>Address</dt><dd><c:out value="${customer.address}" /></dd>
    <dt>Email</dt><dd><c:out value="${customer.email}" /></dd>
    <dt>Phone</dt><dd><c:out value="${customer.phoneNumber}" /></dd>
    <dt>Status</dt><dd><c:out value="${customer.status}" /></dd>
    <dt>Created</dt><dd><c:out value="${customer.createdAt}" /></dd>
    <dt>Updated</dt><dd><c:out value="${customer.updatedAt}" /></dd>
</dl>
<a href="${editUrl}">Edit customer</a>
</body>
</html>
