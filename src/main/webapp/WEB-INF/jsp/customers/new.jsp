<%@ page contentType="text/html; charset=UTF-8" pageEncoding="UTF-8" %>
<%@ taglib prefix="form" uri="http://www.springframework.org/tags/form" %>
<%@ taglib prefix="c" uri="jakarta.tags.core" %>
<c:url var="registrationUrl" value="/customers" />
<c:url var="homeUrl" value="/" />
<!DOCTYPE html>
<html lang="en">
<head><meta charset="UTF-8"><title>Register customer</title></head>
<body>
<h1>Register customer</h1>
<form:form method="post" action="${registrationUrl}" modelAttribute="customerForm">
    <label>First name <form:input path="firstName" maxlength="100" required="required" /></label>
    <form:errors path="firstName" />
    <label>Middle name <form:input path="middleName" maxlength="100" /></label>
    <form:errors path="middleName" />
    <label>Last name <form:input path="lastName" maxlength="100" required="required" /></label>
    <form:errors path="lastName" />
    <label>Address <form:textarea path="address" maxlength="500" /></label>
    <form:errors path="address" />
    <label>Email <form:input path="email" type="email" maxlength="254" /></label>
    <form:errors path="email" />
    <label>Phone number <form:input path="phoneNumber" maxlength="32" /></label>
    <form:errors path="phoneNumber" />
    <button type="submit">Register</button>
</form:form>
<a href="${homeUrl}">Home</a>
</body>
</html>
