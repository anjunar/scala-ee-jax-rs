package com.anjunar.scalaee.rs.container

import com.anjunar.scalaee.reflection.{ClassDescriptor, Method}
import com.anjunar.scalaee.reflection.annotation.reflect
import com.anjunar.scalaee.rs.model.ResourceMethod

/** The resource method that matching chose for a request (Spec 6.5.2, 5.4): Jakarta's name; the class and the method
  * as Reflection describes them, and the model's view of the method.
  */
@reflect trait ResourceInfo:
  def resourceClass: ClassDescriptor[?]
  def resourceMethod: Method[?]
  def resource: ResourceMethod
