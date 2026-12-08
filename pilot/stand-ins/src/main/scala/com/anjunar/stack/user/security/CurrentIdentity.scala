package com.anjunar.stack.user.security

import com.anjunar.scalaee.cdi.context.RequestScoped
import com.anjunar.scalaee.rs.core.SecurityContext
import com.anjunar.stack.platform.persistence.Repository
import com.anjunar.stack.user.User

/** Stand-in: who sends the current request, from the security context the authentication filter set. The
  * application's reads its session and roles from the database.
  */
@RequestScoped
class CurrentIdentity(security: SecurityContext):
  def isAuthenticated: Boolean          = security.userPrincipal.isDefined
  def hasRole(role: String): Boolean    = security.isUserInRole(role)
  def user: User                        =
    val name = security.userPrincipal.map(_.name).getOrElse(throw new IllegalStateException("nobody is signed in"))
    Repository.all[User].find(_.nickName == name).getOrElse(throw new IllegalStateException(s"no user $name"))
